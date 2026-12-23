package org.levimc.launcher.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.levimc.launcher.core.minecraft.LauncherApplication
import androidx.core.content.edit
import android.widget.Toast
import android.view.Gravity
import org.levimc.launcher.R
import androidx.annotation.Keep

@Keep
object NativeBridgeHelper {
    private const val TAG = "NativeBridgeHelper"

    @Volatile
    private var gxcoreLoaded = false

    @Volatile
    private var gxcoreFailure: String? = null

    @JvmStatic
    fun getAppContext(): Context {
        return LauncherApplication.context
    }

    private fun isArm64Process(): Boolean {
        val arch = System.getProperty("os.arch") ?: ""
        if (arch.contains("aarch64") || arch.contains("arm64")) return true
        val cpuAbi = android.os.Build.CPU_ABI ?: ""
        if (cpuAbi.contains("x86") || cpuAbi.contains("armeabi-v7a")) return false
        return cpuAbi.contains("arm64") || cpuAbi.contains("aarch64")
    }

    @JvmStatic
    fun gxcoreFailureReason(): String? = gxcoreFailure

    @JvmStatic
    fun ensureGxCoreLoaded(): Boolean {
        if (!isArm64Process()) {
            return false
        }
        if (gxcoreLoaded) {
            return true
        }
        return synchronized(this) {
            if (gxcoreLoaded) {
                true
            } else {
                try {
                    System.loadLibrary("gxcore")
                    gxcoreLoaded = true
                    gxcoreFailure = null
                    true
                } catch (t: Throwable) {
                    val message = t.message ?: t.javaClass.simpleName
                    if (message != gxcoreFailure) {
                        Log.e(TAG, "Failed to load libgxcore.so: $message")
                    }
                    gxcoreFailure = message
                    false
                }
            }
        }
    }

    @JvmStatic
    fun scanImage(inputPath: String): Boolean {
        if (!ensureGxCoreLoaded()) {
            return false
        }
        return nativeScanImage(inputPath)
    }

    @JvmStatic
    fun rewriteImage(inputPath: String, outputPath: String): Boolean {
        if (!ensureGxCoreLoaded()) {
            return false
        }
        return nativeRewriteImage(inputPath, outputPath)
    }

    @JvmStatic
    fun bootstrapGxCore(): Boolean {
        if (!ensureGxCoreLoaded()) {
            return false
        }
        return try {
            nativeBootstrapGxCore()
            gxcoreFailure = null
            true
        } catch (t: Throwable) {
            gxcoreFailure = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "libgxcore.so loaded but the core bootstrap failed: $gxcoreFailure")
            false
        }
    }

    @JvmStatic
    fun loadMinecraftRuntime(libraryPath: String, telemetryPath: String?) {
        if (!ensureGxCoreLoaded()) {
            return
        }
        nativeLoadMinecraftRuntime(libraryPath, telemetryPath)?.let { error ->
            throw UnsatisfiedLinkError(error)
        }
    }

    @JvmStatic
    fun getPrefs(name: String): SharedPreferences {
        return getAppContext().getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    @JvmStatic
    fun getBoolean(prefsName: String, key: String, defaultValue: Boolean = false): Boolean {
        return try {
            getPrefs(prefsName).getBoolean(key, defaultValue)
        } catch (t: Throwable) {
            defaultValue
        }
    }

    @JvmStatic
    fun putBoolean(prefsName: String, key: String, value: Boolean) {
        try {
            getPrefs(prefsName).edit { putBoolean(key, value) }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun getString(prefsName: String, key: String, defaultValue: String? = null): String? {
        return try {
            getPrefs(prefsName).getString(key, defaultValue)
        } catch (t: Throwable) {
            defaultValue
        }
    }

    @JvmStatic
    fun putString(prefsName: String, key: String, value: String) {
        try {
            getPrefs(prefsName).edit { putString(key, value) }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun isLauncherManagedLoginEnabled(): Boolean {
        return try {
            val json = getString("feature_settings", "settings_json", null)
            if (!json.isNullOrEmpty()) {
                val obj = JSONObject(json)
                obj.optBoolean("launcherManagedMcLoginEnabled", false)
            } else {
                false
            }
        } catch (t: Throwable) {
            false
        }
    }

    @JvmStatic
    fun showInvalidLicenseOverlay() {
    }

    @JvmStatic
    private external fun nativeScanImage(inputPath: String): Boolean

    @JvmStatic
    private external fun nativeRewriteImage(inputPath: String, outputPath: String): Boolean

    @JvmStatic
    private external fun nativeBootstrapGxCore()

    @JvmStatic
    private external fun nativeLoadMinecraftRuntime(libraryPath: String, telemetryPath: String?): String?
}
