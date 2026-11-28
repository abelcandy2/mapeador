package br.com.toquefisico

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update

class MapperService : AccessibilityService() {
    private data class Physical(val device: Device, val id: Int, val code: Int)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var manager: WindowManager
    private lateinit var overlay: LayoutOverlay
    private lateinit var output: GestureOutput
    private lateinit var store: ProfileStore
    private var config = Config()
    private var foreground = ""
    private var profile: Profile? = null
    private var paused = false
    private var editing = false
    private var saving = false
    private var attached = false
    private var cursor = Point()
        set(value) {
            field = value
            if (::overlay.isInitialized) {
                val current = profile
                overlay.aimVector = if (current != null) aim(value, current.deadZone, current.exponent) else Point()
            }
        }
    private val held = mutableMapOf<Physical, Action>()
    private val consumed = mutableSetOf<Physical>()
    private val toggled = mutableSetOf<Action>()
    private val mouseButtons = mutableMapOf<Int, Int>()
    private val mouseMasks = listOf(1, 2, 4, 8, 16)
    private val inputManager by lazy { getSystemService(InputManager::class.java) }
    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) = Unit
        override fun onInputDeviceRemoved(deviceId: Int) {
            if (held.keys.any { it.id == deviceId } || toggled.isNotEmpty()) reset()
            consumed.removeAll { it.id == deviceId }
            mouseButtons.remove(deviceId)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) setForeground("")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val windowContext = if (Build.VERSION.SDK_INT >= 31) {
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            createWindowContext(display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        } else this
        manager = windowContext.getSystemService(WindowManager::class.java)
        store = ProfileStore(this)
        output = GestureOutput(this, { latency ->
            RuntimeState.status.update { it.copy(latencyMs = latency, error = null) }
        }, {
            held.clear()
            toggled.clear()
            cursor = Point()
            RuntimeState.status.update { it.copy(error = "Gesto interrompido pelo Android. Solte e pressione novamente.") }
        })
        overlay = LayoutOverlay(windowContext, {
            reset()
            RuntimeState.status.update { it.copy(resolution = "${overlay.width} × ${overlay.height} px") }
        }, { capturing ->
            RuntimeState.status.update { it.copy(capturing = capturing) }
            if (!capturing) {
                mouseButtons.clear()
                val changed = held.keys.removeAll { it.device == Device.MOUSE }
                // A toggled touch must not remain active after the pointer is lost.
                val hadToggles = toggled.isNotEmpty()
                toggled.clear()
                cursor = Point()
                if (changed || hadToggles) updateContacts()
            }
        }, { focused ->
            if (focused) requestCapture()
            else if (attached && wantsCapture()) reset()
        }, ::saveLayout, { edit(false) }).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setOnFocusChangeListener { _, focused -> if (focused) requestCapture() }
            setOnCapturedPointerListener { _, event -> mouse(event) }
        }
        inputManager.registerInputDeviceListener(inputListener, null)
        ContextCompat.registerReceiver(this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        RuntimeState.status.value = RuntimeStatus(connected = true)
        scope.launch {
            store.config.catch { report("Não foi possível carregar os perfis locais.") }.collect {
                config = it
                selectProfile()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (event.contentChangeTypes != 0) return
        if (pkg == packageName && event.className?.toString() != MainActivity::class.java.name) return
        setForeground(pkg)
    }

    private fun setForeground(pkg: String) {
        if (foreground == pkg) return
        foreground = pkg
        RuntimeState.status.update { it.copy(foreground = pkg) }
        selectProfile()
    }

    private fun selectProfile() {
        if (!::overlay.isInitialized) return
        val next = if (config.noticeAccepted && foreground != packageName) {
            config.profiles.find { it.packageName == foreground }
        } else null
        if (profile == next) return
        reset()
        profile = next
        editing = false
        overlay.editing = false
        refreshOverlay()
    }

    private fun saveLayout(layout: Profile) {
        if (saving || !editing) return
        val original = profile ?: return
        saving = true
        scope.launch {
            try {
                store.update { state ->
                    state.copy(profiles = state.profiles.map {
                        if (it.packageName == original.packageName) it.copy(
                            controls = it.controls.mapValues { (action, previous) ->
                                layout.controls.getValue(action).copy(mode = previous.mode)
                            },
                            grid = layout.grid,
                            landscape = layout.landscape, portrait = layout.portrait
                        ).validate() else it
                    })
                }
                if (editing && foreground == original.packageName) edit(false)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                report("Não foi possível salvar o layout.")
            } finally {
                saving = false
            }
        }
    }

    private fun edit(enabled: Boolean) {
        reset()
        editing = enabled
        overlay.editing = enabled
        refreshOverlay()
    }

    private fun refreshOverlay() {
        val shown = profile != null && (!paused || editing)
        overlay.profile = profile
        if (!shown) {
            removeOverlay()
            return
        }
        val capture = wantsCapture()
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!editing) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (!capture) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 30) {
                setFitInsetsTypes(0)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            if (!capture) releaseCapture()
            if (attached) manager.updateViewLayout(overlay, params)
            else {
                manager.addView(overlay, params)
                attached = true
            }
            if (capture) {
                overlay.requestFocus()
                overlay.post { requestCapture() }
            }
        } catch (_: WindowManager.BadTokenException) {
            report("O Android recusou a janela de sobreposição.")
        }
    }

    private fun wantsCapture() = !paused && !editing && profile?.captureMouse == true

    private fun requestCapture() {
        if (attached && wantsCapture() && overlay.hasWindowFocus() && overlay.isFocused && !overlay.hasPointerCapture()) {
            overlay.requestPointerCapture()
        }
    }

    private fun releaseCapture() {
        if (overlay.hasPointerCapture()) overlay.releasePointerCapture()
        mouseButtons.clear()
        RuntimeState.status.update { it.copy(capturing = false) }
    }

    private fun removeOverlay() {
        if (!attached) return
        attached = false
        releaseCapture()
        manager.removeViewImmediate(overlay)
    }

    private fun reset() {
        if (::output.isInitialized) output.clear()
        held.clear()
        toggled.clear()
        cursor = Point()
    }

    private fun report(message: String) = RuntimeState.status.update { it.copy(error = message) }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.deviceId < 0 || !event.isFromSource(InputDevice.SOURCE_KEYBOARD)) return false
        val id = Physical(Device.KEY, event.deviceId, event.keyCode)
        if (event.action == KeyEvent.ACTION_UP) return release(id, event.eventTime)
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (id in consumed) return true
        val active = profile ?: return false
        val binding = Binding(Device.KEY, id.code, event.isShiftPressed, event.isCtrlPressed)
        if (event.isAltPressed || event.isMetaPressed || event.repeatCount > 0) return false
        val action = actionFor(active, binding) ?: return false
        when (action) {
            Action.PAUSE -> {
                paused = !paused
                RuntimeState.status.update { it.copy(paused = paused, latencyMs = null) }
                edit(false)
            }
            Action.EDIT -> edit(!editing)
            else -> {
                if (paused || editing || !attached || overlay.width == 0) return false
                press(id, active, action, event.eventTime)
            }
        }
        consumed += id
        return true
    }

    private fun actionFor(profile: Profile, binding: Binding): Action? =
        profile.bindings.entries.firstOrNull { binding in it.value }?.key

    private fun press(id: Physical, profile: Profile, action: Action, time: Long) {
        val control = profile.controls[action]
        if (action !in touchActions) {
            held[id] = action
        } else if (control != null) {
            when (control.mode) {
                TouchMode.TAP -> {
                    output.tap(action, overlay.contact(profile, control).center, time)
                    return
                }
                TouchMode.HOLD -> held[id] = action
                TouchMode.TOGGLE -> if (!toggled.remove(action)) toggled.add(action)
            }
        }
        updateContacts(time)
    }

    private fun release(id: Physical, time: Long): Boolean {
        val handled = consumed.remove(id)
        if (held.remove(id) != null) updateContacts(time)
        return handled
    }

    private fun mouse(event: MotionEvent): Boolean {
        val active = profile ?: return false
        if (!wantsCapture() || overlay.width == 0) return false
        val meta = event.metaState
        val chordAllowed = meta and (KeyEvent.META_ALT_ON or KeyEvent.META_META_ON) == 0
        fun binding(device: Device, code: Int) = Binding(device, code,
            meta and KeyEvent.META_SHIFT_ON != 0, meta and KeyEvent.META_CTRL_ON != 0)
        val previous = mouseButtons[event.deviceId] ?: 0
        val next = when (event.actionMasked) {
            MotionEvent.ACTION_CANCEL -> 0
            MotionEvent.ACTION_BUTTON_PRESS -> event.buttonState or event.actionButton
            MotionEvent.ACTION_BUTTON_RELEASE -> event.buttonState and event.actionButton.inv()
            else -> event.buttonState
        }
        mouseButtons[event.deviceId] = next
        for (code in mouseMasks.filter { (previous xor next) and it != 0 }) {
            val id = Physical(Device.MOUSE, event.deviceId, code)
            if (next and code == 0) release(id, event.eventTime)
            else if (chordAllowed) {
                actionFor(active, binding(Device.MOUSE, code))?.let { press(id, active, it, event.eventTime) }
            }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                val radius = overlay.aimRadius(active).coerceAtLeast(1f)
                val scale = active.sensitivity / radius
                var nextCursor = cursor
                for (sample in 0 until event.historySize) {
                    val delta = Point(event.getHistoricalX(sample), event.getHistoricalY(sample))
                    nextCursor = (nextCursor + delta * scale).limited()
                }
                cursor = (nextCursor + Point(event.x, event.y) * scale).limited()
                if (Action.AIM in held.values) updateContacts(event.eventTime)
            }
            MotionEvent.ACTION_SCROLL -> if (chordAllowed) {
                for ((axis, code) in listOf(MotionEvent.AXIS_VSCROLL to 1, MotionEvent.AXIS_HSCROLL to 2)) {
                    val direction = event.getAxisValue(axis).compareTo(0f)
                    if (direction == 0) continue
                    val action = actionFor(active, binding(Device.SCROLL, code * direction)) ?: continue
                    val id = Physical(Device.SCROLL, event.deviceId, code * direction)
                    val control = active.controls.getValue(action)
                    if (control.mode == TouchMode.HOLD) {
                        output.tap(action, overlay.contact(active, control).center, event.eventTime)
                    } else press(id, active, action, event.eventTime)
                }
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
        return true
    }

    private fun updateContacts(time: Long? = null) {
        val active = profile ?: return
        if (paused || editing || !attached || overlay.width == 0) return
        val actions = held.values.toSet()
        val vector = movement(Action.LEFT in actions, Action.RIGHT in actions, Action.UP in actions, Action.DOWN in actions)
        val contacts = buildMap {
            if (vector != Point()) put(Action.UP, overlay.contact(active, active.controls.getValue(Action.UP), vector))
            if (Action.AIM in actions) {
                put(Action.AIM, overlay.contact(active, active.controls.getValue(Action.AIM), overlay.aimVector))
            }
            for (action in (actions + toggled).intersect(touchActions.toSet())) {
                put(action, overlay.contact(active, active.controls.getValue(action)))
            }
        }
        output.update(contacts, time)
    }

    override fun onInterrupt() {
        reset()
    }

    override fun onDestroy() {
        if (::output.isInitialized) {
            inputManager.unregisterInputDeviceListener(inputListener)
            unregisterReceiver(screenReceiver)
            output.close()
            removeOverlay()
        }
        RuntimeState.status.value = RuntimeStatus()
        scope.cancel()
        super.onDestroy()
    }
}
