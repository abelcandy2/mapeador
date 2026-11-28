package br.com.toquefisico

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[SettingsViewModel::class] }
    private val reboundKeys = mutableSetOf<Pair<Int, Int>>()
    private var swallowMouseUp = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val activityCallback = window.callback
        window.callback = object : Window.Callback by activityCallback {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                handleKey(event) || activityCallback.dispatchKeyEvent(event)
        }
        setContent {
            SettingsScreen(model, onTheme = { dark ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
    }

    override fun onPause() {
        model.cancelBind()
        reboundKeys.clear()
        swallowMouseUp = false
        super.onPause()
    }

    private fun handleKey(event: KeyEvent): Boolean {
        val physical = event.deviceId to event.keyCode
        if (event.action == KeyEvent.ACTION_UP && reboundKeys.remove(physical)) return true
        if (physical in reboundKeys) return true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            !KeyEvent.isModifierKey(event.keyCode) && !event.isAltPressed && !event.isMetaPressed
        ) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && model.waiting.value) {
                model.cancelBind()
                reboundKeys += physical
                return true
            }
            if (model.record(Binding(Device.KEY, event.keyCode, event.isShiftPressed, event.isCtrlPressed))) {
                reboundKeys += physical
                return true
            }
        }
        return false
    }

    private fun MotionEvent.binding(device: Device, code: Int) = Binding(device, code,
        metaState and KeyEvent.META_SHIFT_ON != 0, metaState and KeyEvent.META_CTRL_ON != 0)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            model.pointer(event.x, event.y)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swallowMouseUp = model.record(event.binding(Device.MOUSE, MotionEvent.BUTTON_PRIMARY))
                    if (swallowMouseUp) return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (swallowMouseUp) {
                    swallowMouseUp = false
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            model.pointer(event.x, event.y)
            val binding = when (event.actionMasked) {
                MotionEvent.ACTION_BUTTON_PRESS -> event.actionButton.takeIf { it != MotionEvent.BUTTON_PRIMARY }
                    ?.let { event.binding(Device.MOUSE, it) }
                MotionEvent.ACTION_SCROLL -> {
                    val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                    val h = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
                    when {
                        v != 0f -> event.binding(Device.SCROLL, v.compareTo(0f))
                        h != 0f -> event.binding(Device.SCROLL, 2 * h.compareTo(0f))
                        else -> null
                    }
                }
                else -> null
            }
            if (binding != null && model.record(binding)) return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
}
