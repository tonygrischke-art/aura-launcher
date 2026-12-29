package com.aetheria.aura.shizuku

import android.content.Context
import android.content.pm.PackageManager
import android.os.Parcel
import rikka.shizuku.Shizuku

/**
 * Typed action whitelist for Shizuku privileged actions.
 *
 * No raw shell commands are ever accepted from the model or from a web page.
 * Every action must be explicitly listed here with a corresponding handler.
 *
 * Chat80: Shizuku UserService integration — typed actions only.
 */
enum class ShizukuAction(val code: Int, val label: String) {
    TOGGLE_AIRPLANE_MODE(1, "Toggle airplane mode"),
    TOGGLE_WIFI(2, "Toggle Wi-Fi"),
    TOGGLE_BLUETOOTH(3, "Toggle Bluetooth"),
    SET_BRIGHTNESS(4, "Set screen brightness"),
    OPEN_SETTINGS(5, "Open Settings app"),
    REBOOT(6, "Reboot device"),
    TOGGLE_DND(7, "Toggle Do Not Disturb"),
    SET_VOLUME(8, "Set media volume");

    companion object {
        fun fromCode(code: Int): ShizukuAction? {
            return values().firstOrNull { it.code == code }
        }
    }
}

/**
 * Result of a Shizuku action execution.
 */
sealed class ShizukuResult {
    data class Success(val message: String) : ShizukuResult()
    data class Failure(val reason: String) : ShizukuResult()
    data class NotAvailable(val reason: String = "Shizuku service not available") : ShizukuResult()
    data class NotAuthorized(val reason: String = "Shizuku permission not granted") : ShizukuResult()
    data class NotImplemented(val reason: String = "Action not yet implemented") : ShizukuResult()
}

/**
 * Executes typed Shizuku actions through the Shizuku UserService binding.
 *
 * No raw shell commands are accepted. All actions go through the whitelist above.
 * Uses Shizuku-API v13 (dev.rikka.shizuku:api) via Binder IPC.
 */
class ShizukuActionExecutor(private val context: Context) {

    /**
     * Check if Shizuku service is available (bound and responding).
     */
    fun isAvailable(): Boolean {
        return Shizuku.pingBinder()
    }

    /**
     * Check if the app has been granted Shizuku permission.
     * Returns PackageManager.PERMISSION_GRANTED (0) or PERMISSION_DENIED (-1).
     */
    fun checkPermission(): Int {
        return Shizuku.checkSelfPermission()
    }

    /**
     * Request Shizuku permission from the user. The result arrives via
     * [Shizuku.addRequestPermissionResultListener].
     */
    fun requestPermission(requestCode: Int) {
        Shizuku.requestPermission(requestCode)
    }

    /**
     * Bind to the Shizuku UserService for privileged action execution.
     */
    fun bindService(component: android.content.ComponentName, connection: android.content.ServiceConnection): Boolean {
        val args = Shizuku.UserServiceArgs(component)
            .daemon(false)
            .tag("aura")
        Shizuku.bindUserService(args, connection)
        return true
    }

    /**
     * Unbind from the Shizuku UserService.
     */
    fun unbindService(connection: android.content.ServiceConnection) {
        val args = Shizuku.UserServiceArgs(
            android.content.ComponentName(context.packageName, "com.aetheria.aura.shizuku.ShizukuUserService")
        )
        Shizuku.unbindUserService(args, connection, true)
    }

    /**
     * Execute a typed action through Shizuku. Returns the result.
     * Only whitelisted actions are accepted.
     */
    suspend fun execute(action: ShizukuAction, args: Map<String, String> = emptyMap()): ShizukuResult {
        if (!isAvailable()) {
            return ShizukuResult.NotAvailable()
        }
        if (checkPermission() != PackageManager.PERMISSION_GRANTED) {
            return ShizukuResult.NotAuthorized()
        }

        return when (action) {
            ShizukuAction.TOGGLE_AIRPLANE_MODE -> ShizukuResult.NotImplemented("Airplane mode toggle not yet implemented via Shizuku transact")
            ShizukuAction.TOGGLE_WIFI -> ShizukuResult.NotImplemented("Wi-Fi toggle not yet implemented via Shizuku transact")
            ShizukuAction.TOGGLE_BLUETOOTH -> ShizukuResult.NotImplemented("Bluetooth toggle not yet implemented via Shizuku transact")
            ShizukuAction.SET_BRIGHTNESS -> ShizukuResult.NotImplemented("Brightness control not yet implemented via Shizuku transact")
            ShizukuAction.OPEN_SETTINGS -> ShizukuResult.NotImplemented("Open Settings not yet implemented via Shizuku transact")
            ShizukuAction.REBOOT -> ShizukuResult.NotImplemented("Reboot not yet implemented via Shizuku transact")
            ShizukuAction.TOGGLE_DND -> ShizukuResult.NotImplemented("DND toggle not yet implemented via Shizuku transact")
            ShizukuAction.SET_VOLUME -> ShizukuResult.NotImplemented("Volume control not yet implemented via Shizuku transact")
        }
    }

    /**
     * Build a Parcel for Shizuku transact calls. Only string/int/boolean values
     * are accepted — no arbitrary code execution.
     */
    private fun buildParcel(values: Map<String, Any>): Parcel {
        val data = Parcel.obtain()
        data.writeInterfaceToken("com.aetheria.aura.shizuku.ShizukuUserService")
        data.writeInt(values.size)
        for ((key, value) in values) {
            data.writeString(key)
            when (value) {
                is String -> data.writeString(value)
                is Int -> data.writeInt(value)
                is Boolean -> data.writeInt(if (value) 1 else 0)
            }
        }
        return data
    }
}
