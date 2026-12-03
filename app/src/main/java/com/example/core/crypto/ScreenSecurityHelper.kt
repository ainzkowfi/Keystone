package com.example.core.crypto

import android.app.Activity
import android.os.Build
import android.view.WindowManager

object ScreenSecurityHelper {

    fun isRunningOnEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val product = Build.PRODUCT.lowercase()
        val brand = Build.BRAND.lowercase()
        val device = Build.DEVICE.lowercase()

        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            fingerprint.contains("emu") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            model.contains("cuttlefish") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("cutf_cvm") ||
            hardware.contains("vsoc") ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            product.contains("cf_") ||
            (brand.startsWith("generic") && device.startsWith("generic"))
    }

    /**
     * Enables FLAG_SECURE by default on physical devices to block screenshots and recents previews.
     * On emulator environments (including cloud streaming previews), defaults to false so the
     * preview display is not blacked out by SurfaceFlinger unless the user explicitly enables it.
     */
    fun shouldEnableFlagSecure(userOverride: Boolean?): Boolean {
        return userOverride ?: !isRunningOnEmulator()
    }

    fun applyFlagSecure(activity: Activity, enabled: Boolean) {
        if (enabled) {
            activity.window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
