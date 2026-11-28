package br.com.toquefisico

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.hypot
import kotlin.math.pow

val profileJson = Json {
    prettyPrint = true
    encodeDefaults = true
}

@Serializable
data class Point(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(other: Point) = Point(x + other.x, y + other.y)
    operator fun minus(other: Point) = Point(x - other.x, y - other.y)
    operator fun times(factor: Float) = Point(x * factor, y * factor)
    val length get() = hypot(x, y)
    fun limited() = if (length > 1f) this * (1f / length) else this
}

fun movement(left: Boolean, right: Boolean, up: Boolean, down: Boolean): Point {
    return Point(
        (right.compareTo(false) - left.compareTo(false)).toFloat(),
        (down.compareTo(false) - up.compareTo(false)).toFloat()
    ).limited()
}

fun aim(cursor: Point, deadZone: Float, exponent: Float): Point {
    val distance = cursor.length
    if (distance <= deadZone) return Point()
    val strength = ((distance.coerceAtMost(1f) - deadZone) / (1f - deadZone)).pow(exponent)
    return cursor * (strength / distance)
}

@Serializable
enum class Device { KEY, MOUSE, SCROLL }

@Serializable
data class Binding(val device: Device = Device.KEY, val code: Int, val shift: Boolean = false, val ctrl: Boolean = false)

@Serializable
enum class Action(val label: String) {
    UP("Mover para cima"), LEFT("Mover para a esquerda"), DOWN("Mover para baixo"),
    RIGHT("Mover para a direita"), AIM("Segurar mira"), ATTACK("Ataque"),
    SUPER("Super"), GADGET("Gadget"), HYPER("Hipercarga"), EMOTE("Emotes"),
    PAUSE("Pausar / ativar"), EDIT("Editar sobre o jogo")
}

@Serializable
enum class TouchMode(val label: String) { TAP("Curto"), HOLD("Enquanto pressionado"), TOGGLE("Alternado") }

@Serializable
data class Control(val center: Point, val radius: Float, val mode: TouchMode = TouchMode.TAP)

@Serializable
data class Viewport(val topLeft: Point = Point(), val bottomRight: Point = Point(1f, 1f))

@Serializable
data class Profile(
    val packageName: String = "com.supercell.brawlstars",
    val name: String = "Brawl Stars",
    val bindings: Map<Action, List<Binding>> = initialBindings(),
    val controls: Map<Action, Control> = initialControls(),
    val landscape: Viewport = Viewport(),
    val portrait: Viewport = Viewport(),
    val opacity: Float = .5f,
    val sensitivity: Float = 1f,
    val deadZone: Float = .08f,
    val exponent: Float = 1f,
    val grid: Boolean = true,
    val captureMouse: Boolean = true
)

@Serializable
enum class Theme(val label: String) { SYSTEM("Sistema"), LIGHT("Claro"), DARK("Escuro") }

@Serializable
data class Config(
    val noticeAccepted: Boolean = false,
    val theme: Theme = Theme.SYSTEM,
    val profiles: List<Profile> = listOf(Profile())
)

private fun initialBindings() = mapOf(
    Action.UP to listOf(Binding(code = 51), Binding(code = 19)),
    Action.LEFT to listOf(Binding(code = 29), Binding(code = 21)),
    Action.DOWN to listOf(Binding(code = 47), Binding(code = 20)),
    Action.RIGHT to listOf(Binding(code = 32), Binding(code = 22)),
    Action.AIM to listOf(Binding(Device.MOUSE, 2)),
    Action.ATTACK to listOf(Binding(Device.MOUSE, 1), Binding(code = 62)),
    Action.SUPER to listOf(Binding(code = 33)),
    Action.GADGET to listOf(Binding(code = 45)),
    Action.HYPER to listOf(Binding(code = 46)),
    Action.EMOTE to listOf(Binding(code = 48)),
    Action.PAUSE to listOf(Binding(code = 138)),
    Action.EDIT to listOf(Binding(code = 137))
)

val touchActions = listOf(Action.ATTACK, Action.SUPER, Action.GADGET, Action.HYPER, Action.EMOTE)

private fun initialControls() = mapOf(
    Action.UP to Control(Point(.16f, .76f), .13f),
    Action.AIM to Control(Point(.85f, .76f), .12f),
    Action.ATTACK to Control(Point(.85f, .76f), .043f),
    Action.SUPER to Control(Point(.76f, .83f), .048f),
    Action.GADGET to Control(Point(.68f, .88f), .038f),
    Action.HYPER to Control(Point(.65f, .74f), .036f),
    Action.EMOTE to Control(Point(.93f, .42f), .035f)
)

fun Profile.validate(): Profile {
    require(packageName.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+"))) {
        "Informe um pacote Android válido."
    }
    require(name.isNotBlank() && name.length <= 60) { "Use um nome de 1 a 60 caracteres." }
    require(controls.keys == initialControls().keys && bindings.keys == Action.entries.toSet()) {
        "O perfil precisa incluir todos os controles e atalhos."
    }
    require(opacity in .1f..1f && sensitivity in .1f..4f && deadZone in 0f.. .5f && exponent in .4f..3f) {
        "Há parâmetros de mira ou opacidade fora do intervalo."
    }
    for ((action, control) in controls) {
        require(control.center.x in 0f..1f && control.center.y in 0f..1f && control.radius in .015f.. .3f) {
            "Posição ou raio inválido em ${action.label}."
        }
    }
    for (viewport in listOf(landscape, portrait)) {
        require(viewport.topLeft.x in 0f..1f && viewport.topLeft.y in 0f..1f &&
            viewport.bottomRight.x in 0f..1f && viewport.bottomRight.y in 0f..1f &&
            viewport.bottomRight.x - viewport.topLeft.x >= .15f &&
            viewport.bottomRight.y - viewport.topLeft.y >= .15f) { "Área calibrada inválida." }
    }
    val all = bindings.values.flatten()
    require(all.distinct().size == all.size) { "Dois atalhos usam a mesma combinação." }
    require(Action.entries.all { bindings.getValue(it).size <= 4 }) { "Use até quatro atalhos por ação." }
    require(bindings.getValue(Action.PAUSE).isNotEmpty() && bindings.getValue(Action.EDIT).isNotEmpty()) {
        "Mantenha atalhos de teclado para pausa e edição."
    }
    for ((action, list) in bindings) {
        require(list.all {
            when (it.device) {
                Device.KEY -> it.code in 1..1000 && it.code !in listOf(59, 60, 113, 114)
                Device.MOUSE -> it.code in listOf(1, 2, 4, 8, 16)
                Device.SCROLL -> it.code in -2..2 && it.code != 0
            } && (action !in listOf(Action.PAUSE, Action.EDIT) || it.device == Device.KEY) &&
                (it.device != Device.SCROLL || action in touchActions)
        }) { "Entrada incompatível com ${action.label}." }
    }
    return this
}
