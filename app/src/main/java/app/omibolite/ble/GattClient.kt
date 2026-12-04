package app.omibolite.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import app.omibolite.DebugLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.UUID

class GattException(message: String) : Exception(message)

data class Notification(val characteristic: UUID, val value: ByteArray)

/**
 * Minimal coroutine wrapper over [BluetoothGatt]. Android allows only one
 * outstanding GATT operation at a time, so every call is serialised through
 * [opLock] and resumed from the matching callback.
 *
 * Callers must hold BLUETOOTH_CONNECT (API 31+) before using this class.
 */
@SuppressLint("MissingPermission")
class GattClient(private val context: Context, private val device: BluetoothDevice) {

    private val opLock = Mutex()
    @Volatile private var pending: CompletableDeferred<Any?>? = null
    @Volatile private var connectWaiter: CompletableDeferred<Unit>? = null
    @Volatile private var gatt: BluetoothGatt? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _notifications = MutableSharedFlow<Notification>(extraBufferCapacity = 64)
    val notifications: SharedFlow<Notification> = _notifications.asSharedFlow()

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            DebugLog.d("GATT state=$newState status=$status")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                _connected.value = true
                connectWaiter?.complete(Unit)
            } else {
                _connected.value = false
                val err = GattException("disconnected (status $status)")
                connectWaiter?.completeExceptionally(err)
                pending?.completeExceptionally(err)
                g.close()
                if (gatt === g) gatt = null
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = finish(status, Unit)

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = finish(status, mtu)

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) =
            finish(status, Unit)

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) =
            finish(status, Unit)

        // API 33+ delivers the value directly.
        override fun onCharacteristicRead(
            g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int,
        ) = finish(status, value)

        @Deprecated("Pre-API 33 path")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) finish(status, c.value ?: ByteArray(0))
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            _notifications.tryEmit(Notification(c.uuid, value))
        }

        @Deprecated("Pre-API 33 path")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                _notifications.tryEmit(Notification(c.uuid, c.value ?: ByteArray(0)))
            }
        }
    }

    private fun finish(status: Int, result: Any?) {
        val p = pending ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) p.complete(result)
        else p.completeExceptionally(GattException("GATT status $status"))
    }

    private suspend fun <T> op(timeoutMs: Long = 5_000, start: (BluetoothGatt) -> Boolean): T =
        opLock.withLock {
            val g = gatt ?: throw GattException("not connected")
            val d = CompletableDeferred<Any?>()
            pending = d
            try {
                if (!start(g)) throw GattException("operation rejected by stack")
                @Suppress("UNCHECKED_CAST")
                withTimeout(timeoutMs) { d.await() } as T
            } finally {
                pending = null
            }
        }

    val address: String get() = device.address

    /** Human-readable table of services and characteristics, for the debug log. */
    fun dumpServices(): List<String> = gatt?.services.orEmpty().flatMap { s ->
        listOf("Service ${s.uuid}") + s.characteristics.map { c ->
            val p = c.properties
            val flags = listOfNotNull(
                "R".takeIf { p and BluetoothGattCharacteristic.PROPERTY_READ != 0 },
                "W".takeIf { p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 },
                "WnR".takeIf { p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 },
                "N".takeIf { p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 },
                "I".takeIf { p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 },
            ).joinToString("/")
            "  ${c.uuid.toString().substring(4, 8).uppercase()} [$flags]"
        }
    }

    suspend fun connect(timeoutMs: Long = 10_000) {
        val waiter = CompletableDeferred<Unit>()
        connectWaiter = waiter
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw GattException("connectGatt returned null")
        try {
            withTimeout(timeoutMs) { waiter.await() }
        } catch (t: Throwable) {
            close()
            throw t
        } finally {
            connectWaiter = null
        }
    }

    /** Returns the negotiated MTU, or the BLE default (23) if the request fails. */
    suspend fun requestMtu(mtu: Int): Int =
        runCatching { op<Int> { it.requestMtu(mtu) } }.getOrDefault(23)

    suspend fun discoverServices() {
        op<Unit>(timeoutMs = 10_000) { it.discoverServices() }
    }

    /** The primary service: exact UUID first, then any service whose UUID starts with 0000abcd. */
    fun service(uuid: UUID): BluetoothGattService? {
        val services = gatt?.services ?: return null
        return services.firstOrNull { it.uuid == uuid }
            ?: services.firstOrNull { it.uuid.toString().startsWith(uuid.toString().substring(0, 8), true) }
    }

    fun characteristic(service: UUID, uuid: UUID): BluetoothGattCharacteristic? =
        service(service)?.getCharacteristic(uuid)
            ?: gatt?.services?.firstNotNullOfOrNull { it.getCharacteristic(uuid) }

    private fun requireChar(service: UUID, uuid: UUID) =
        characteristic(service, uuid) ?: throw GattException("characteristic $uuid not found")

    suspend fun read(service: UUID, uuid: UUID): ByteArray {
        val c = requireChar(service, uuid)
        return op { it.readCharacteristic(c) }
    }

    suspend fun write(service: UUID, uuid: UUID, value: ByteArray, preferNoResponse: Boolean = false) {
        val c = requireChar(service, uuid)
        val props = c.properties
        val noResp = props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val withResp = props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        val type = when {
            preferNoResponse && noResp -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            withResp -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            noResp -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            else -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        op<Unit> { g ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, value, type) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    c.writeType = type
                    c.value = value
                    g.writeCharacteristic(c)
                }
            }
        }
    }

    suspend fun setNotifications(service: UUID, uuid: UUID, enable: Boolean) {
        val c = requireChar(service, uuid)
        val g = gatt ?: throw GattException("not connected")
        if (!g.setCharacteristicNotification(c, enable)) throw GattException("setCharacteristicNotification failed")
        val cccd = c.getDescriptor(OmiboProtocol.CCCD) ?: return
        val value = when {
            !enable -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ->
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        op<Unit> { gg ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gg.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    cccd.value = value
                    gg.writeDescriptor(cccd)
                }
            }
        }
    }

    fun close() {
        gatt?.let {
            it.disconnect()
            it.close()
        }
        gatt = null
        _connected.value = false
    }
}
