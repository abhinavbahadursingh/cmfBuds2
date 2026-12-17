package dev.buddeck.buds

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.protocol.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/**
 * Finds the bonded buds and opens the RFCOMM socket. Owner: buds features.
 * Only one app can hold this socket at a time: Nothing X must be closed.
 */
class BluetoothLinkOpener(private val context: Context) {

    @SuppressLint("MissingPermission") // checked in requirePermission()
    suspend fun open(): Link = withContext(Dispatchers.IO) {
        requirePermission()
        val adapter = adapter()
            ?: throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "This phone has no Bluetooth")
        if (!adapter.isEnabled) throw BudDeckException(BudDeckErrorCode.BLUETOOTH_OFF, "Bluetooth is off")

        val device = adapter.bondedDevices.orEmpty().firstOrNull { it.name?.endsWith(DEVICE_NAME_SUFFIX) == true }
            ?: throw BudDeckException(
                BudDeckErrorCode.DEVICE_NOT_BONDED,
                "No paired device named \"…$DEVICE_NAME_SUFFIX\". Pair the buds in Bluetooth settings first.",
            )

        val socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
        try {
            socket.connect()
        } catch (e: IOException) {
            runCatching { socket.close() }
            if (audioConnected(adapter)) {
                throw BudDeckException(
                    BudDeckErrorCode.SOCKET_BUSY,
                    "The buds are connected but refused the control socket. Nothing X may be holding it.",
                    e,
                )
            }
            throw BudDeckException(
                BudDeckErrorCode.IO_ERROR,
                "Could not reach the buds. Take them out of the case and make sure they are connected.",
                e,
            )
        }
        Link(RfcommTransport(socket), device.name ?: DEVICE_NAME_SUFFIX, device.address)
    }

    private fun requirePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw BudDeckException(BudDeckErrorCode.PERMISSION_DENIED, "Nearby devices permission is needed")
        }
    }

    private fun adapter(): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    @SuppressLint("MissingPermission")
    private fun audioConnected(adapter: BluetoothAdapter): Boolean = runCatching {
        adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
            adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
    }.getOrDefault(false)

    companion object {
        const val DEVICE_NAME_SUFFIX = "CMF Buds 2a"
        val SERVICE_UUID: UUID = UUID.fromString("aeac4a03-dff5-498f-843a-34487cf133eb")
    }
}

/** Blocking socket streams wrapped for the coroutine-based [Transport]. */
class RfcommTransport(private val socket: BluetoothSocket) : Transport {
    override suspend fun open() = Unit // opened by BluetoothLinkOpener

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }

    override suspend fun read(buffer: ByteArray): Int = withContext(Dispatchers.IO) {
        try {
            socket.inputStream.read(buffer)
        } catch (e: IOException) {
            -1
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }
}

/** First-connect backup, kept across app restarts. */
class SharedPrefsBackupStore(context: Context) : OriginalBackupStore {
    private val prefs = context.getSharedPreferences("original_backup", Context.MODE_PRIVATE)

    override fun load(address: String): OriginalBackup? {
        val gestures = prefs.getString("$address.gestures", null) ?: return null
        return OriginalBackup(
            gestures = gestures,
            eqPreset = prefs.getString("$address.eqPreset", null),
            customEq = prefs.getString("$address.customEq", null),
        )
    }

    override fun save(address: String, backup: OriginalBackup) {
        prefs.edit()
            .putString("$address.gestures", backup.gestures)
            .putString("$address.eqPreset", backup.eqPreset)
            .putString("$address.customEq", backup.customEq)
            .commit()
    }
}
