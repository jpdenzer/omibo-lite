package app.omibolite.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.omibolite.BuildConfig
import app.omibolite.ui.screens.CropScreen
import app.omibolite.ui.screens.PickScreen
import app.omibolite.ui.screens.QrScreen
import app.omibolite.ui.screens.ScanScreen
import app.omibolite.ui.screens.TransferScreen

private val blePermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmiboApp(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (vm.isBluetoothOn) vm.startScan()
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) {
            if (vm.isBluetoothOn) vm.startScan() else enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
    }
    // System Photo Picker: no storage permission needed.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        vm.onMediaPicked(uri)
    }

    fun scan() {
        val granted = blePermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        when {
            !granted -> permissions.launch(blePermissions)
            !vm.isBluetoothOn -> enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> vm.startScan()
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.dismissMessage()
        }
    }

    BackHandler(
        enabled = state.screen == Screen.Crop || state.screen == Screen.Qr ||
            (state.screen == Screen.Transfer && state.transfer.done),
    ) {
        vm.back()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text("Omibo Lite")
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val m = Modifier.padding(padding)
        androidx.compose.foundation.layout.Box(m) {
            when (state.screen) {
                Screen.Scan -> ScanScreen(state, onScan = ::scan, onConnect = vm::connect)
                Screen.Pick -> PickScreen(
                    state,
                    onPick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    onQr = vm::openQr,
                    onDisconnect = vm::disconnect,
                )
                Screen.Crop -> CropScreen(state, vm)
                Screen.Qr -> QrScreen(
                    state,
                    onTextChange = vm::setQrText,
                    onCaptionChange = vm::setQrCaption,
                    onSend = vm::sendQr,
                    onBack = vm::back,
                )
                Screen.Transfer -> TransferScreen(state, onCancel = vm::cancelTransfer, onDone = vm::back)
            }
        }
    }
}
