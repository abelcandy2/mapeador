package br.com.toquefisico

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

internal data class Contact(val center: Point, val target: Point)

internal class GestureOutput(
    private val service: AccessibilityService,
    private val onLatency: (Long) -> Unit,
    private val onFailure: () -> Unit
) {
    private data class Segment(val stroke: StrokeDescription, val end: Point)
    private val handler = Handler(Looper.getMainLooper())
    private val target = mutableMapOf<Action, Contact>()
    private val pulses = LinkedHashMap<Action, ArrayDeque<Point>>()
    private var continued = emptyMap<Action, Segment>()
    private var sending = false
    private var closed = false
    private var inputTime: Long? = null

    fun update(contacts: Map<Action, Contact>, eventTime: Long? = null) {
        target.clear()
        target.putAll(contacts)
        markInput(eventTime)
    }

    fun tap(action: Action, point: Point, eventTime: Long) {
        val queue = pulses.getOrPut(action) { ArrayDeque() }
        if (queue.size < 4) queue.addLast(point)
        markInput(eventTime)
    }

    fun clear() {
        target.clear()
        pulses.clear()
        inputTime = null
        send()
    }

    fun close() {
        clear()
        closed = true
        handler.removeCallbacksAndMessages(null)
    }

    private fun markInput(eventTime: Long?) {
        if (hasWork() && eventTime != null && inputTime == null) inputTime = eventTime
        send()
    }

    private fun path(from: Point, to: Point) = Path().apply {
        moveTo(from.x, from.y)
        if (from != to) lineTo(to.x, to.y)
    }

    private fun hasWork() = target.isNotEmpty() || continued.isNotEmpty() || pulses.isNotEmpty()

    private fun send() {
        if (closed || sending || !hasWork()) return
        val duration = 16L
        val next = mutableMapOf<Action, Segment>()
        val builder = GestureDescription.Builder()
        for (action in continued.keys + target.keys + pulses.keys) {
            val old = continued[action]
            val contact = target[action]
            val queue = pulses[action]
            val pulse = queue?.removeFirstOrNull()
            if (queue?.isEmpty() == true) pulses.remove(action)
            val start = old?.end ?: contact?.center ?: checkNotNull(pulse)
            val end = contact?.target ?: start
            val hold = contact != null
            val elapsed = if (!hold && old != null) 1L else duration
            val stroke = old?.stroke?.continueStroke(path(start, end), 0, elapsed, hold)
                ?: StrokeDescription(path(start, end), 0, elapsed, hold)
            builder.addStroke(stroke)
            if (hold) next[action] = Segment(stroke, end)
        }
        continued = next
        sending = true
        val time = inputTime
        inputTime = null
        val accepted = service.dispatchGesture(builder.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                sending = false
                send()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                fail()
            }
        }, handler)
        if (accepted) {
            time?.let { onLatency((SystemClock.uptimeMillis() - it).coerceAtLeast(0)) }
        } else {
            fail()
        }
    }

    private fun fail() {
        sending = false
        continued = emptyMap()
        target.clear()
        pulses.clear()
        inputTime = null
        if (!closed) onFailure()
    }
}
