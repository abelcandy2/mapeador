@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package br.com.toquefisico

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

private val darkColors = darkColorScheme(
    primary = Color(0xFF8BE8CC), onPrimary = Color(0xFF003829),
    primaryContainer = Color(0xFF125343), onPrimaryContainer = Color(0xFFAAF5DE),
    surface = Color(0xFF101917), surfaceContainer = Color(0xFF202C28),
    surfaceContainerHigh = Color(0xFF27352F), onSurface = Color(0xFFE1EEE8)
)
private val lightColors = lightColorScheme(
    primary = Color(0xFF006753), onPrimary = Color.White,
    primaryContainer = Color(0xFFA8F2D9), onPrimaryContainer = Color(0xFF00382C),
    surface = Color(0xFFF6FAF7), surfaceContainer = Color(0xFFE7F0EA),
    surfaceContainerHigh = Color(0xFFDEEAE3), onSurface = Color(0xFF15231D)
)

private enum class Page(val label: String) { START("Início"), PROFILES("Perfis"), TEST("Teste") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    model: SettingsViewModel,
    onTheme: (Boolean) -> Unit,
    openSettings: () -> Unit
) {
    val loadedConfig by model.config.collectAsStateWithLifecycle()
    val config = loadedConfig
    if (config == null) {
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        return
    }
    val runtime by RuntimeState.status.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val waiting by model.waiting.collectAsStateWithLifecycle()
    val dark = when (config.theme) {
        Theme.SYSTEM -> isSystemInDarkTheme()
        Theme.LIGHT -> false
        Theme.DARK -> true
    }
    SideEffect { onTheme(dark) }
    var page by rememberSaveable { mutableStateOf(Page.START) }
    val profileSaver = remember {
        Saver<Profile?, String>(
            save = { it?.let { profile -> profileJson.encodeToString(profile) } },
            restore = { profileJson.decodeFromString<Profile>(it) }
        )
    }
    var draft by rememberSaveable(stateSaver = profileSaver) { mutableStateOf<Profile?>(null) }
    var originalPackage by rememberSaveable { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    DisposableEffect(page) {
        model.setTesting(page == Page.TEST)
        onDispose { model.setTesting(false) }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            model.message.value = null
        }
    }
    fun edit(profile: Profile, pkg: String = profile.packageName) {
        model.cancelBind()
        originalPackage = pkg
        draft = profile
        page = Page.PROFILES
    }

    val openLocalDocument = remember {
        object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }
    val createLocalDocument = remember {
        object : ActivityResultContracts.CreateDocument("application/json") {
            override fun createIntent(context: Context, input: String): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }
    val import = rememberLauncherForActivityResult(openLocalDocument) { uri ->
        uri?.let { model.importProfile(it) { profile -> edit(profile) } }
    }
    val export = rememberLauncherForActivityResult(createLocalDocument) { uri ->
        val current = draft
        if (uri != null && current != null) model.exportProfile(uri, current)
    }
    BackHandler(draft != null || waiting) {
        if (waiting) model.cancelBind() else draft = null
    }
    MaterialTheme(colorScheme = if (dark) darkColors else lightColors) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Toque Físico", fontWeight = FontWeight.Bold) },
                    actions = {
                        Surface(
                            modifier = Modifier.padding(end = 16.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = if (runtime.connected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Text(if (runtime.connected) "Serviço conectado" else "Serviço desligado",
                                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbar) }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                TabRowFor(page) {
                    model.cancelBind()
                    page = it
                }
                key(page, draft != null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(
                            Modifier.widthIn(max = 900.dp).fillMaxWidth()
                                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            when (page) {
                                Page.START -> StartPage(config, runtime, openSettings, model)
                                Page.PROFILES -> {
                                    val profile = draft
                                    if (profile == null) {
                                        ProfileList(config, { edit(it) }, {
                                            edit(Profile(packageName = "", name = "Novo perfil"), "")
                                        }, { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
                                    } else {
                                        ProfileEditor(
                                            profile = profile,
                                            update = { draft = it },
                                            onBack = { model.cancelBind(); draft = null },
                                            onSave = {
                                                model.cancelBind()
                                                model.save(profile, originalPackage.ifEmpty { "<novo>" }) { draft = null }
                                            },
                                            onExport = { export.launch("perfil-toque-fisico.json") },
                                            onRemove = if (config.profiles.any { it.packageName == originalPackage })
                                                ({ removing = true }) else null,
                                            model = model
                                        )
                                    }
                                }
                                Page.TEST -> TestPage(model, runtime)
                            }
                        }
                    }
                }
            }
        }
        if (!config.noticeAccepted) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Antes de começar") },
                text = {
                    Text("O uso de um mapeador pode violar os termos de alguns jogos. Confira as regras do jogo antes de ativar e use por sua conta e risco.")
                },
                confirmButton = { Button(onClick = { model.notice() }) { Text("Entendi") } }
            )
        }
        if (removing) {
            AlertDialog(
                onDismissRequest = { removing = false },
                title = { Text("Remover perfil?") },
                text = { Text("Os atalhos e o layout salvos para este aplicativo serão removidos.") },
                confirmButton = {
                    TextButton(onClick = {
                        removing = false
                        model.cancelBind()
                        model.remove(originalPackage) { draft = null }
                    }) { Text("Remover") }
                },
                dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancelar") } }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabRowFor(page: Page, select: (Page) -> Unit) {
    PrimaryTabRow(selectedTabIndex = page.ordinal) {
        for (tab in Page.entries) {
            Tab(selected = page == tab, onClick = { select(tab) }, text = { Text(tab.label) })
        }
    }
}

@Composable
private fun StartPage(config: Config, runtime: RuntimeStatus, openSettings: () -> Unit, model: SettingsViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Teclado e mouse\ncomo controles de toque",
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text("O perfil do aplicativo entra em ação quando ele abre. Você pode ajustar os controles diretamente sobre a tela.")
            Button(onClick = openSettings) {
                Text(if (runtime.connected) "Gerenciar serviço" else "Ativar acessibilidade")
            }
        }
    }
    Section("Primeiros passos") {
        Text("1. Em Acessibilidade, abra Apps instalados e habilite Toque Físico.")
        Text("2. Abra um aplicativo configurado. O Android concede o overlay ao próprio serviço.")
        Text("3. No perfil inicial, use F7 para editar e F8 para pausar ou retomar.")
    }
    Section("Aparência") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Theme.entries.forEach { theme ->
                FilterChip(selected = config.theme == theme, onClick = { model.theme(theme) }, label = { Text(theme.label) })
            }
        }
    }
    Text("Os perfis e as configurações ficam neste dispositivo.",
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ProfileList(config: Config, edit: (Profile) -> Unit, new: () -> Unit, import: () -> Unit) {
    Text("Perfis por aplicativo", style = MaterialTheme.typography.headlineSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = new) { Text("Novo perfil") }
        OutlinedButton(onClick = import) { Text("Importar JSON") }
    }
    if (config.profiles.isEmpty()) Text("Crie ou importe um perfil para começar.")
    for (profile in config.profiles.sortedBy { it.name.lowercase() }) {
        Card(onClick = { edit(profile) }, modifier = Modifier.fillMaxWidth()) {
            ListItem(
                supportingContent = { Text(profile.packageName) },
                trailingContent = { Text("Editar", color = MaterialTheme.colorScheme.primary) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            ) {
                Text(profile.name, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ProfileEditor(
    profile: Profile,
    update: (Profile) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onRemove: (() -> Unit)?,
    model: SettingsViewModel
) {
    var target by remember { mutableStateOf<Action?>(null) }
    var portrait by remember { mutableStateOf(false) }
    val waiting by model.waiting.collectAsStateWithLifecycle()
    TextButton(onClick = onBack) { Text("Voltar para perfis") }
    OutlinedTextField(profile.name, { update(profile.copy(name = it)) }, Modifier.fillMaxWidth(),
        label = { Text("Nome") }, singleLine = true)
    OutlinedTextField(profile.packageName, { update(profile.copy(packageName = it.trim())) }, Modifier.fillMaxWidth(),
        label = { Text("Pacote Android") }, supportingText = { Text("Exemplo com.supercell.brawlstars") }, singleLine = true)

    Section("Layout e mira") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!portrait, { portrait = false }, { Text("Paisagem") })
            FilterChip(portrait, { portrait = true }, { Text("Retrato") })
        }
        LayoutPreview(profile, portrait)
        Text("Abra o aplicativo do perfil e use o atalho de edição para mover, redimensionar ou calibrar a área em cada orientação.")
        SettingSlider("Opacidade dos controles", profile.opacity, .1f..1f) { update(profile.copy(opacity = it)) }
        SettingSlider("Sensibilidade", profile.sensitivity, .1f..4f) { update(profile.copy(sensitivity = it)) }
        SettingSlider("Zona morta", profile.deadZone, 0f.. .5f) { update(profile.copy(deadZone = it)) }
        SettingSlider("Curva de resposta", profile.exponent, .4f..3f) { update(profile.copy(exponent = it)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Capturar ponteiro")
            Switch(checked = profile.captureMouse, onCheckedChange = { update(profile.copy(captureMouse = it)) })
        }
        Text("Desative a captura para usar somente o teclado se o Android ou o DeX não entregar cliques ou deltas ao overlay.",
            style = MaterialTheme.typography.bodySmall)
    }
    Section("Atalhos") {
        Text("Adicione ou remova até quatro entradas por ação. Use Shift ou Ctrl junto da tecla, do clique ou da roda.")
        for (action in Action.entries) {
            val bindings = profile.bindings.getValue(action)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(action.label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                TextButton(enabled = !waiting && bindings.size < 4, onClick = {
                    target = action
                    model.beginBind { binding ->
                        val owner = profile.bindings.entries.firstOrNull { binding in it.value }?.key
                        if (owner != null) {
                            model.message.value = "${binding.label()} já está em ${owner.label}."
                        } else {
                            try {
                                val next = profile.copy(bindings = profile.bindings + (action to (bindings + binding)))
                                update(next.validate())
                            } catch (error: IllegalArgumentException) {
                                model.message.value = error.message
                            }
                        }
                    }
                }) { Text("Adicionar") }
            }
            if (waiting && target == action) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pressione a tecla, o botão ou a roda.", Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { model.cancelBind() }) { Text("Cancelar") }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (binding in bindings) {
                    val removable = !waiting && (bindings.size > 1 || action !in listOf(Action.PAUSE, Action.EDIT))
                    InputChip(selected = false, onClick = {
                        update(profile.copy(bindings = profile.bindings + (action to (bindings - binding))))
                    }, enabled = removable, label = { Text(binding.label() + if (removable) "  ×" else "") })
                }
            }
            val control = profile.controls[action]
            if (control != null && action in touchActions) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (mode in TouchMode.entries) {
                        FilterChip(selected = control.mode == mode, enabled = !waiting, onClick = {
                            update(profile.copy(controls = profile.controls + (action to control.copy(mode = mode))))
                        }, label = { Text(mode.label) })
                    }
                }
            }
            HorizontalDivider()
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave, enabled = !waiting) { Text("Salvar perfil") }
        OutlinedButton(onClick = onExport, enabled = !waiting) { Text("Exportar JSON") }
        onRemove?.let { TextButton(onClick = it, enabled = !waiting) { Text("Remover perfil") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Text("$label · ${(value * 100).roundToInt() / 100.0}")
    val slider = remember(range) { SliderState(value, trackRange = range) }
    slider.value = value
    Slider(state = slider, onValueChange = change)
}

@Composable
private fun LayoutPreview(profile: Profile, portrait: Boolean) {
    val edge = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.widthIn(max = if (portrait) 168.dp else 460.dp).fillMaxWidth()
            .aspectRatio(if (portrait) 10f / 16f else 16f / 10f).background(background, MaterialTheme.shapes.medium)) {
            val region = if (portrait) profile.portrait else profile.landscape
            val left = region.topLeft.x * size.width
            val top = region.topLeft.y * size.height
            val w = (region.bottomRight.x - region.topLeft.x) * size.width
            val h = (region.bottomRight.y - region.topLeft.y) * size.height
            if (profile.grid) for (i in 1..19) {
                val x = left + i * w / 20
                val y = top + i * h / 20
                drawLine(edge.copy(alpha = .12f), Offset(x, top), Offset(x, top + h))
                drawLine(edge.copy(alpha = .12f), Offset(left, y), Offset(left + w, y))
            }
            for (control in profile.controls.values) {
                val center = Offset(left + control.center.x * w, top + control.center.y * h)
                val radius = minOf(w, h) * control.radius
                drawCircle(edge.copy(alpha = profile.opacity * .20f), radius, center)
                drawCircle(edge.copy(alpha = profile.opacity), radius, center, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun TestPage(model: SettingsViewModel, runtime: RuntimeStatus) {
    val input by model.input.collectAsStateWithLifecycle()
    Section("Teste de entrada") {
        Text("Mova o mouse sobre esta tela ou pressione uma tecla. O teste recebe eventos nesta janela.",
            style = MaterialTheme.typography.bodyMedium)
        Text(input.last, style = MaterialTheme.typography.headlineSmall)
        Text(input.position?.let { "Mouse em x ${it.x.roundToInt()}, y ${it.y.roundToInt()} px" } ?: "Mouse aguardando movimento")
    }
    Section("Diagnóstico do serviço") {
        Text("Pacote observado · ${runtime.foreground.ifEmpty { "aguardando evento de janela" }}")
        Text("Pausa · ${if (runtime.paused) "sim" else "não"}")
        Text("Captura do mouse · ${if (runtime.capturing) "ativa" else "inativa"}")
        Text("Último overlay · ${runtime.resolution.ifEmpty { "aguardando perfil ativo" }}")
        Text("Entrada até envio do gesto · ${runtime.latencyMs?.let { "$it ms" } ?: "aguardando gesto"}")
        runtime.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
