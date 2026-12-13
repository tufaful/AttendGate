package com.example.core.biometric

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import com.example.core.security.CryptoUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class UsbFingerprintDeviceManager(private val context: Context) {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isDeviceConnected = MutableStateFlow(false)
    val isDeviceConnected: StateFlow<Boolean> = _isDeviceConnected.asStateFlow()

    private val _deviceName = MutableStateFlow<String?>(null)
    val deviceName: StateFlow<String?> = _deviceName.asStateFlow()

    private val _lastCapturedTemplate = MutableStateFlow<String?>(null)
    val lastCapturedTemplate: StateFlow<String?> = _lastCapturedTemplate.asStateFlow()

    private val _capturedTemplates = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val capturedTemplates: SharedFlow<String> = _capturedTemplates.asSharedFlow()

    private var readerJob: Job? = null
    private var activeDeviceId: Int? = null
    private val permissionAction = "${context.packageName}.USB_FINGERPRINT_PERMISSION"

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbManager.ACTION_USB_DEVICE_DETACHED -> refreshConnectedDevices()
                permissionAction -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (granted && device != null) {
                        startReaderSession(device)
                    }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(usbReceiver, filter)
            }
        }
        refreshConnectedDevices()
    }

    fun refreshConnectedDevices() {
        val deviceList = usbManager?.deviceList ?: emptyMap()
        if (deviceList.isNotEmpty()) {
            val device = deviceList.values.first()
            _isDeviceConnected.value = true
            _deviceName.value = device.productName?.takeIf { it.isNotBlank() }
                ?: "USB Fingerprint Reader (${device.vendorId}:${device.productId})"
            ensurePermissionAndListen(device)
        } else {
            _isDeviceConnected.value = false
            _deviceName.value = null
            stopReaderSession()
        }
    }

    private fun ensurePermissionAndListen(device: UsbDevice) {
        val manager = usbManager ?: return
        if (manager.hasPermission(device)) {
            startReaderSession(device)
        } else {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                device.deviceId,
                Intent(permissionAction).setPackage(context.packageName),
                flags
            )
            runCatching { manager.requestPermission(device, pendingIntent) }
        }
    }

    private fun startReaderSession(device: UsbDevice) {
        if (activeDeviceId == device.deviceId && readerJob?.isActive == true) return
        stopReaderSession()
        activeDeviceId = device.deviceId

        readerJob = scope.launch {
            var connection: UsbDeviceConnection? = null
            var claimedInterface: UsbInterface? = null
            try {
                connection = usbManager?.openDevice(device) ?: return@launch
                var inEndpoint: UsbEndpoint? = null
                for (i in 0 until device.interfaceCount) {
                    val iface = device.getInterface(i)
                    for (e in 0 until iface.endpointCount) {
                        val ep = iface.getEndpoint(e)
                        if (ep.direction == UsbConstants.USB_DIR_IN &&
                            (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK ||
                                ep.type == UsbConstants.USB_ENDPOINT_XFER_INT)
                        ) {
                            claimedInterface = iface
                            inEndpoint = ep
                            break
                        }
                    }
                    if (inEndpoint != null) break
                }

                val iface = claimedInterface ?: return@launch
                val ep = inEndpoint ?: return@launch
                if (!connection.claimInterface(iface, true)) return@launch

                val bufferSize = ep.maxPacketSize.coerceIn(64, 4096)
                val buffer = ByteArray(bufferSize)
                while (isActive) {
                    val bytesRead = connection.bulkTransfer(ep, buffer, buffer.size, 350)
                    if (bytesRead > 0) {
                        val payload = buffer.copyOf(bytesRead)
                        val hash = "FP_${CryptoUtils.sha256Hex(payload).take(24).uppercase()}"
                        emitCapture(hash)
                        delay(700L)
                    } else {
                        delay(80L)
                    }
                }
            } catch (_: Throwable) {
                // Keep device state cleanly recoverable on unplug/replug
            } finally {
                runCatching {
                    if (claimedInterface != null) connection?.releaseInterface(claimedInterface)
                    connection?.close()
                }
            }
        }
    }

    private fun stopReaderSession() {
        readerJob?.cancel()
        readerJob = null
        activeDeviceId = null
    }

    private fun emitCapture(templateHash: String) {
        _lastCapturedTemplate.value = templateHash
        _capturedTemplates.tryEmit(templateHash)
    }

    fun simulateCapture(templateHash: String) {
        if (templateHash.isBlank()) return
        emitCapture(templateHash.trim())
    }

    fun release() {
        stopReaderSession()
        scope.cancel()
        runCatching {
            context.unregisterReceiver(usbReceiver)
        }
    }
}
