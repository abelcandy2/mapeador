package br.com.toquefisico

import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow

data class RuntimeStatus(
    val connected: Boolean = false,
    val foreground: String = "",
    val paused: Boolean = false,
    val capturing: Boolean = false,
    val latencyMs: Long? = null,
    val resolution: String = "",
    val error: String? = null
)

object RuntimeState {
    val status = MutableStateFlow(RuntimeStatus())
}

fun Binding.label(): String {
    val input = when (device) {
        Device.KEY -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
        Device.MOUSE -> when (code) {
            1 -> "Clique esquerdo"
            2 -> "Clique direito"
            4 -> "Clique central"
            8 -> "Mouse voltar"
            else -> "Mouse avançar"
        }
        Device.SCROLL -> when (code) {
            1 -> "Scroll ↑"
            -1 -> "Scroll ↓"
            2 -> "Scroll →"
            else -> "Scroll ←"
        }
    }
    return listOfNotNull("Ctrl".takeIf { ctrl }, "Shift".takeIf { shift }, input).joinToString(" + ")
}
