package com.usbanywhere

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.usbanywhere.catalog.UsbDeviceCatalog
import com.usbanywhere.gamepad.GamepadInputManager
import com.usbanywhere.gaming.sunshine.SunshineHandoffManager
import com.usbanywhere.server.UsbHostManager
import com.usbanywhere.server.UsbIpServerService
import com.usbanywhere.theme.USBAnywhereTheme
import com.usbanywhere.ui.AppNavHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"

        fun computeScreenBrightness(
            keepAwake: Boolean,
            oledDimMode: Boolean,
            temporarilyAwake: Boolean
        ): Float = if (keepAwake && oledDimMode && !temporarilyAwake) {
            0.01f
        } else {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    private fun applyScreenDimPolicy() {
        val keepAwake = com.usbanywhere.data.AppPreferences.isKeepAwake(this)
        val oledDim = com.usbanywhere.data.AppPreferences.isOledDimMode(this)
        if (keepAwake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val lp = window.attributes
        lp.screenBrightness = computeScreenBrightness(keepAwake, oledDim, temporarilyAwake = false)
        window.attributes = lp
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.usbanywhere.data.AppLanguage.wrap(newBase))
    }

    override fun onResume() {
        super.onResume()
        applyScreenDimPolicy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.usbanywhere.data.AppLanguage.applyToApplication(this)
        enableEdgeToEdge()
        val appCtx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            com.usbanywhere.data.AppPreferences.syncComponentState(appCtx)
            UsbDeviceCatalog.initialize(appCtx)
        }
        SunshineHandoffManager.initialize(applicationContext)
        handleUsbAttachedIntent(intent)

        val isTv = isAndroidTv()
        Log.i(TAG, "USBAnywhere initialized. Running on Android TV / 10-foot mode: $isTv")

        setContent {
            applyScreenDimPolicy()
            USBAnywhereTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavHost(isTvMode = isTv)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUsbAttachedIntent(intent)
    }

    private fun handleUsbAttachedIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val appCtx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                UsbHostManager.get(appCtx).refreshDevices()
                if (com.usbanywhere.data.AppPreferences.isAutostartOnUsb(appCtx) &&
                    !UsbIpServerService.serverStats.value.isRunning
                ) {
                    UsbIpServerService.startService(appCtx)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to handle USB_DEVICE_ATTACHED intent: ${e.message}")
            }
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        GamepadInputManager.handleMotionEvent(event)
        return super.dispatchGenericMotionEvent(event)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (SunshineHandoffManager.processKeyEvent(event)) {
            return true
        }
        GamepadInputManager.handleKeyEvent(event)
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        super.onDestroy()
        SunshineHandoffManager.shutdown()
    }

    private fun isAndroidTv(): Boolean {
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }
}
