package br.com.toquefisico

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.round

// The service creates this view and supplies its editor and pointer callbacks.
@SuppressLint("ViewConstructor")
internal class LayoutOverlay(
    context: Context,
    private val onGeometry: () -> Unit,
    private val onCaptureChange: (Boolean) -> Unit,
    private val onWindowFocus: (Boolean) -> Unit,
    private val onSave: (Profile) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {
    var profile: Profile? = null
        set(value) {
            field = value
            invalidate()
        }
    var aimVector = Point()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var editing = false
        set(value) {
            field = value
            focusedControl = null
            calibration = 0
            preview = false
            hint = ""
            invalidate()
        }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val px get() = resources.displayMetrics.density
    private var focusedControl: Action? = null
    private var dragging = false
    private var resizing = false
    private var calibration = 0
    private var corner = Point()
    private var preview = false
    private var hint = ""
    private val menu = listOf("Grade", "Calibrar", "Prévia", "Cancelar", "Salvar")

    private val landscape get() = width >= height
    private fun viewport(profile: Profile) = if (landscape) profile.landscape else profile.portrait
    private fun bounds(profile: Profile): RectF {
        val area = viewport(profile)
        return RectF(area.topLeft.x * width, area.topLeft.y * height,
            area.bottomRight.x * width, area.bottomRight.y * height)
    }

    private fun localCenter(control: Control, area: RectF) = Point(
        area.left + area.width() * control.center.x, area.top + area.height() * control.center.y
    )

    private fun scale(area: RectF) = minOf(area.width(), area.height()).coerceAtLeast(1f)

    fun aimRadius(profile: Profile) = profile.controls.getValue(Action.AIM).radius * scale(bounds(profile))

    fun contact(profile: Profile, control: Control, vector: Point = Point()): Contact {
        val area = bounds(profile)
        val center = localCenter(control, area)
        val endpoint = center + vector * (control.radius * scale(area))
        val location = IntArray(2)
        getLocationOnScreen(location)
        fun screen(point: Point) = Point(
            point.x.coerceIn(area.left, (area.right - 1).coerceAtLeast(area.left)) + location[0],
            point.y.coerceIn(area.top, (area.bottom - 1).coerceAtLeast(area.top)) + location[1]
        )
        return Contact(screen(center), screen(endpoint))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onGeometry()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        onWindowFocus(hasWindowFocus)
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        onCaptureChange(hasCapture)
    }

    private fun color(color: Int, alpha: Int = 255, outline: Boolean = false) {
        ink.color = color
        ink.alpha = alpha
        ink.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
        ink.strokeWidth = 1.5f * px
    }

    override fun onDraw(canvas: Canvas) {
        val current = profile ?: return
        val area = bounds(current)
        val teal = Color.rgb(99, 245, 213)
        if (editing && !preview) {
            if (current.grid) {
                color(teal, 95)
                for (step in 1..19) {
                    val x = area.left + area.width() * step / 20f
                    val y = area.top + area.height() * step / 20f
                    canvas.drawLine(x, area.top, x, area.bottom, ink)
                    canvas.drawLine(area.left, y, area.right, y, ink)
                }
            }
            color(teal, outline = true)
            canvas.drawRect(area, ink)
        }
        val alpha = if (editing && !preview) 220 else (current.opacity * 255).toInt()
        for ((action, control) in current.controls) {
            val position = localCenter(control, area)
            val radius = control.radius * scale(area)
            color(Color.BLACK, alpha / 2)
            canvas.drawCircle(position.x, position.y, radius, ink)
            color(if (action == focusedControl) Color.YELLOW else teal, alpha, outline = true)
            canvas.drawCircle(position.x, position.y, radius, ink)
            color(Color.WHITE, alpha)
            ink.textAlign = Paint.Align.CENTER
            ink.textSize = 12 * px
            val label = when (action) {
                Action.UP -> "Movimento"
                Action.AIM -> "Mira"
                else -> action.label
            }
            // The initial attack marker and the aim ring share a center.
            val offset = if (action == Action.AIM) -.65f * radius else 0f
            canvas.drawText(label, position.x, position.y + offset + 4 * px, ink)
        }
        if (!editing) {
            if (aimVector.x != 0f || aimVector.y != 0f) {
                val control = current.controls.getValue(Action.AIM)
                val center = localCenter(control, area)
                val radius = control.radius * scale(area)
                color(teal, alpha)
                canvas.drawCircle(
                    (center.x + aimVector.x * radius).coerceIn(area.left, area.right),
                    (center.y + aimVector.y * radius).coerceIn(area.top, area.bottom),
                    4 * px, ink
                )
            }
            return
        }
        color(Color.rgb(13, 27, 35), 245)
        canvas.drawRect(0f, 0f, width.toFloat(), 79 * px, ink)
        color(Color.WHITE)
        ink.textAlign = Paint.Align.CENTER
        ink.textSize = 14 * px
        menu.forEachIndexed { index, label ->
            canvas.drawText(label, width * (index + .5f) / menu.size, 30 * px, ink)
        }
        ink.textSize = 12 * px
        canvas.drawText(when {
            hint.isNotEmpty() -> hint
            calibration == 1 -> "Toque no canto superior esquerdo da área do jogo"
            calibration == 2 -> "Toque no canto inferior direito da área do jogo"
            preview -> "Prévia • toque em Prévia para voltar à edição"
            else -> "Arraste pelo centro para mover ou pela borda para redimensionar"
        }, width / 2f, 65 * px, ink)
        if (calibration == 2) canvas.drawCircle(corner.x * width, corner.y * height, 5 * px, ink)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val current = profile ?: return false
        if (!editing) return false
        val point = Point(event.x, event.y)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            dragging = false
            hint = ""
            if (event.y < 48 * px) {
                when ((event.x * menu.size / width).toInt().coerceIn(menu.indices)) {
                    0 -> profile = current.copy(grid = !current.grid)
                    1 -> { calibration = 1; preview = false }
                    2 -> { preview = !preview; calibration = 0 }
                    3 -> onCancel()
                    4 -> onSave(current)
                }
                invalidate()
                return true
            }
            if (preview) return true
            if (calibration > 0) {
                val fraction = Point((point.x / width).coerceIn(0f, 1f), (point.y / height).coerceIn(0f, 1f))
                if (calibration == 1) {
                    corner = Point(fraction.x, if (event.y < 80 * px) 0f else fraction.y)
                    calibration = 2
                } else if (fraction.x - corner.x >= .15f && fraction.y - corner.y >= .15f) {
                    val area = Viewport(corner, fraction)
                    profile = if (landscape) current.copy(landscape = area) else current.copy(portrait = area)
                    calibration = 0
                } else {
                    hint = "Escolha uma área maior, abaixo e à direita do primeiro canto."
                }
                invalidate()
                return true
            }
            val area = bounds(current)
            focusedControl = current.controls.entries
                .filter { (point - localCenter(it.value, area)).length <= it.value.radius * scale(area) + 8 * px }
                .minByOrNull { it.value.radius }?.key
            focusedControl?.let {
                val control = current.controls.getValue(it)
                resizing = (point - localCenter(control, area)).length > control.radius * scale(area) * .68f
                dragging = true
            }
            invalidate()
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && dragging) {
            val action = focusedControl ?: return true
            val area = bounds(current)
            val control = current.controls.getValue(action)
            fun snap(value: Float) = if (current.grid) round(value * 20) / 20 else value
            val newControl = if (resizing) {
                val radius = (point - localCenter(control, area)).length / scale(area)
                control.copy(radius = radius.coerceIn(.015f, .3f))
            } else {
                control.copy(center = Point(snap((point.x - area.left) / area.width()).coerceIn(0f, 1f),
                    snap((point.y - area.top) / area.height()).coerceIn(0f, 1f)))
            }
            profile = current.copy(controls = current.controls + (action to newControl))
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            dragging = false
            if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        }
        return true
    }
}
