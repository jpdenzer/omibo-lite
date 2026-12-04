package app.omibolite.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import app.omibolite.DebugLog
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class ScannedPin(val device: BluetoothDevice, val name: String, val rssi: Int) {
    val address: String get() = device.address
}

/**
 * Scans for advertising pins. The pin exposes no scannable service UUID, so,
 * like the reference app, we filter on the advertised name.
 * Callers must hold BLUETOOTH_SCAN (API 31+) or ACCESS_FINE_LOCATION (API <= 30).
 */
@SuppressLint("MissingPermission")
class OmiboScanner(context: Context) {

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    val isBluetoothOn: Boolean get() = adapter?.isEnabled == true

    fun scan(): Flow<ScannedPin> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            close(IllegalStateException("Bluetooth is off or unavailable"))
            return@callbackFlow
        }
        val seenOthers = HashSet<String>()
        DebugLog.d("Scan started (filter: name contains ${OmiboProtocol.DEVICE_NAME_TAG})")
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name
                if (OmiboProtocol.isOmiboName(name)) {
                    trySend(ScannedPin(result.device, name!!, result.rssi))
                } else if (name != null && seenOthers.size < 20 && seenOthers.add(name)) {
                    DebugLog.d("Ignored nearby device: \"$name\" (${result.device.address})")
                }
            }

            override fun onScanFailed(errorCode: Int) {
                DebugLog.d("Scan failed, error $errorCode")
                close(IllegalStateException("BLE scan failed ($errorCode)"))
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, cb)
        awaitClose {
            DebugLog.d("Scan stopped")
            runCatching { scanner.stopScan(cb) }
        }
    }
}
