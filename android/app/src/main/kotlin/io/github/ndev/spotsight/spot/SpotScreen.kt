package io.github.ndev.spotsight.spot

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.CameraGate
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.camera.CameraHost
import io.github.ndev.spotsight.camera.CameraPreview
import io.github.ndev.spotsight.camera.CameraUse
import io.github.ndev.spotsight.camera.FocusHeldPill
import io.github.ndev.spotsight.camera.FocusRing
import io.github.ndev.spotsight.camera.FocusTap
import io.github.ndev.spotsight.camera.zoomLabel
import io.github.ndev.spotsight.camera.zoomSteps
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.debug.DebugLog
import io.github.ndev.spotsight.debug.DebugStrip
import io.github.ndev.spotsight.debug.enginesText
import io.github.ndev.spotsight.debug.rememberHealth
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.GuessList
import io.github.ndev.spotsight.ui.Ic
import io.github.ndev.spotsight.ui.Pill
import io.github.ndev.spotsight.ui.RoundButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The camera, and whatever has been frozen or opened to look at. */
@Composable
fun SpotScreen(onChoose: () -> Unit) {
    val app = App.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var still by remember { mutableStateOf<Still?>(null) }
    var opening by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val open: (android.net.Uri) -> Unit = { uri ->
        opening = true
        problem = null
        scope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { Still(Examiner.open(context, uri), null, null, null) } }
            opening = false
            r.onSuccess { still = it }.onFailure {
                DebugLog.error("photo", "A photo couldn't be opened", it)
                problem = "That photo couldn’t be opened"
            }
        }
    }
    val shared by app.sharedPhoto.collectAsState()
    LaunchedEffect(shared) {
        shared?.let {
            app.sharedPhoto.value = null
            open(it)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) open(uri) }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    val s = still
    if (s != null) {
        StillScreen(s, onClose = { still = null })
        return
    }
    CameraGate(extra = { OutlinedButton(onClick = pick) { Text("Look at a photo instead", color = C.text) } }) {
        Live(app, if (opening) "Opening the photo…" else problem, onPhoto = pick, onChoose = onChoose, onFrozen = { still = Still(it.picture, it.things, it.pick, it.spot) })
    }
}

@Composable
private fun Live(app: App, message: String?, onPhoto: () -> Unit, onChoose: () -> Unit, onFrozen: (Frozen) -> Unit) {
    val ui by app.spotter.ui.collectAsState()
    val notice by app.engine.notice.collectAsState()
    val host = app.camera
    val camera by host.camera.collectAsState()
    val zoomInfo by host.zoom.collectAsState()
    val focusMode by host.focusMode.collectAsState()
    val scope = rememberCoroutineScope()
    var aim by rememberSaveable { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var focusTap by remember { mutableStateOf<FocusTap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val picks = app.prefs.picks
    val debug = app.prefs.debug
    // The specialists look closely, so they get a sharper picture. The finder doesn't need one.
    val sharp = aim || picks.active.isNotEmpty()
    val use = remember(sharp) { CameraUse(app.spotter, if (sharp) CameraHost.SHARP else CameraHost.NORMAL, if (sharp) "sharp" else "normal") }
    val far = app.prefs.focusFar
    LaunchedEffect(far) { host.refreshFocus() }

    // Only while the app is on the screen, so the models can be freed when it isn't.
    LifecycleStartEffect(aim) {
        app.spotter.start(aim)
        onStopOrDispose { app.spotter.stop() }
    }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(camera) { torch = false }

    val freeze: (Double?, Double?) -> Unit = { x, y ->
        if (!busy) {
            busy = true
            app.haptic()
            scope.launch {
                val f = withContext(Dispatchers.Default) { runCatching { app.spotter.freeze(x, y) }.getOrNull() }
                busy = false
                if (f != null) onFrozen(f)
            }
        }
    }
    val latest by rememberUpdatedState(ui)
    val onTap by rememberUpdatedState<(Offset, Float, Float) -> Unit> { p, w, h ->
        val at = Fit(w, h, latest.frameW, latest.frameH).at(p)
        if (at != null) freeze(if (aim) null else at.first, if (aim) null else at.second)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.fillMaxSize().testTag("camera-picture")
                .semantics { contentDescription = "Camera picture. Tap something to find out what it is; press and hold to focus." }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, change, _ ->
                        val z = host.zoom.value
                        zoom = (zoom * change).coerceIn(z?.min ?: 1f, z?.max ?: 10f)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = { p -> if (host.focusAt(p.x, p.y)) focusTap = FocusTap(p) },
                        onTap = { p -> onTap(p, size.width.toFloat(), size.height.toFloat()) },
                    )
                },
        ) {
            CameraPreview(Modifier.fillMaxSize(), use, zoom)
            if (aim) AimSquare(ui.frameW, ui.frameH, ui.aimed?.let { C.of(it.group) } ?: C.accent, Modifier.fillMaxSize())
            else Boxes(ui.things, ui.frameW, ui.frameH, Modifier.fillMaxSize(), debug = debug)
            FocusRing(focusTap, Modifier.fillMaxSize())
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val status = when {
                        message != null -> message
                        !ui.ready -> ui.status
                        aim -> "Aim"
                        ui.things.isEmpty() -> "Looking…"
                        else -> "${ui.things.size} in view"
                    }
                    Pill(status, dot = if (ui.ready && message == null) Color(0xFF7EE2A8) else C.amber)
                }
                val cam = camera
                if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                    RoundButton(Ic.torch, "Torch", on = torch) {
                        torch = !torch
                        cam.cameraControl.enableTorch(torch)
                    }
                }
                RoundButton(Ic.photo, "Look at a photo", onClick = onPhoto)
            }
            if (debug) Numbers(app, ui, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            notice?.let { Text(it, color = C.amber, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) }
            if (focusMode == "held") FocusHeldPill(Modifier.padding(bottom = 8.dp)) { host.refreshFocus() }
            if (aim) AimCard(ui.aimed, Specialist.NATURE in picks.active)
            val steps = zoomSteps(zoomInfo)
            if (steps.isNotEmpty()) {
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (z in steps) {
                        val on = kotlin.math.abs(z - zoom) < 0.05f
                        Text(
                            zoomLabel(z), color = if (on) C.bg else C.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(CircleShape).background(if (on) C.text else Color(0x99000000)).clickable { zoom = z }.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color(0xD9090B0C)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // What's being spotted: opens the menus.
                Row(
                    Modifier.weight(1f, fill = false).testTag("choose-button").clip(RoundedCornerShape(50)).background(C.surface2).clickable(onClick = onChoose).padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Ic.choose, contentDescription = null, tint = C.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(if (aim) "Anything" else picks.summary(), color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val closer = if (aim) picks.active.filter { it == Specialist.NATURE } else picks.active.filter { it != Specialist.NATURE }
                        if (closer.isNotEmpty()) Text("+ " + closer.joinToString { it.label.lowercase() }, color = C.accent, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(10.dp))
                ModeSwitch(aim) { aim = it }
            }
        }
    }
}

/** Everything in view, or the one thing in the middle. */
@Composable
private fun ModeSwitch(aim: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(C.surface2).padding(4.dp)) {
        for ((on, icon, label) in listOf(Triple(!aim, Ic.spot, "All"), Triple(aim, Ic.aim, "Aim"))) {
            Row(
                Modifier.testTag("mode-${label.lowercase()}").clip(RoundedCornerShape(50)).background(if (on) C.accent else Color.Transparent)
                    .clickable { if (!on) onChange(label == "Aim") }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = if (on) C.onAccent else C.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, color = if (on) C.onAccent else C.muted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AimCard(a: Aimed?, nature: Boolean) {
    Column(
        Modifier.padding(horizontal = 14.dp).widthIn(max = 460.dp).fillMaxWidth().testTag("aim-card").clip(RoundedCornerShape(18.dp)).background(Color(0xE6131719))
            .border(1.dp, C.line, RoundedCornerShape(18.dp)).padding(9.dp),
    ) {
        if (a == null || a.guesses.isEmpty()) {
            Text("Fill the square with one thing", color = C.muted, fontSize = 14.sp)
        } else {
            GuessList(a.guesses, C.of(a.group), tight = true)
            val hint = when {
                a.group == "nature" -> "A suggestion, not an identification. Never eat something because of it."
                a.living && !nature -> "Tick Plants and wildlife in Choose for the species."
                else -> null
            }
            hint?.let { Text(it, color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, start = 2.dp)) }
        }
    }
}

/** Debug mode's numbers. */
@Composable
private fun Numbers(app: App, ui: SpotUi, modifier: Modifier) {
    val camFps by app.camera.cameraFps.collectAsState()
    val focus by app.camera.focus.collectAsState()
    val health = rememberHealth(true)
    val lines = buildList {
        add("camera %.1f fps · analysed %.1f fps · %d frames · %d×%d".format(camFps, ui.fps, ui.frames, ui.frameW, ui.frameH))
        add("find %.0f ms (%s)%s · look %.0f ms %s".format(ui.msFind, ui.finder, if (ui.resting) " resting" else "", ui.msLook, ui.lookedAt))
        focus?.let { add(it.text()) }
        add(enginesText(Model.entries.filter { app.engine.isLoaded(it) }))
        health?.let { add(it.text()) }
    }
    DebugStrip(lines, ui.times, modifier)
}
