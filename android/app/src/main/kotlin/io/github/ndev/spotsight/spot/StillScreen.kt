package io.github.ndev.spotsight.spot

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.core.plate.Formats
import io.github.ndev.spotsight.core.plate.PlateResult
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.data.Share
import io.github.ndev.spotsight.debug.DebugLog
import io.github.ndev.spotsight.ui.BackBar
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.GuessList
import io.github.ndev.spotsight.ui.Ic
import io.github.ndev.spotsight.ui.PlateGraphic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A picture to look at: a frozen camera frame (with what was boxed in it) or a photo (`things` null: not looked at yet). */
class Still(val picture: Bitmap, val things: List<Shown>?, val pick: Shown?, val spot: DoubleArray?)

/** What's being asked about: something boxed, or a spot that was tapped. */
private class Ask(val thing: Shown?, val spot: DoubleArray?)

/** "What is this?": tap anything in the picture. */
@Composable
fun StillScreen(still: Still, onClose: () -> Unit) {
    val app = App.instance
    val examiner = remember { Examiner(app) }
    var things by remember(still) { mutableStateOf(still.things) }
    var ask by remember(still) { mutableStateOf(if (still.pick != null || still.spot != null) Ask(still.pick, still.spot) else null) }
    var exam by remember(still) { mutableStateOf<Exam?>(null) }
    var failed by remember(still) { mutableStateOf<String?>(null) }
    val image = remember(still) { still.picture.asImageBitmap() }
    BackHandler(onBack = onClose)

    // A photo is looked over first; if there's one main thing in it, that's what's asked about.
    LaunchedEffect(still) {
        if (things != null) return@LaunchedEffect
        val r = withContext(Dispatchers.Default) { runCatching { examiner.find(still.picture) } }
        r.onFailure {
            DebugLog.error("photo", "The photo couldn't be looked over", it)
            failed = "Something went wrong looking at this photo"
        }
        val found = r.getOrDefault(emptyList())
        things = found
        if (ask == null) {
            // The biggest thing, but what's on a table (or a bed, or a sofa) rather than the table.
            val big = found.maxByOrNull { (it.box[2] - it.box[0]) * (it.box[3] - it.box[1]) * if (it.kind in UNDER) 0.2 else 1.0 }
            ask = if (big != null) Ask(big, null) else Ask(null, Spotter.around(0.5, 0.5, still.picture.width, still.picture.height, 0.94))
        }
    }
    LaunchedEffect(ask) {
        val a = ask ?: return@LaunchedEffect
        exam = null
        failed = null
        val t0 = System.nanoTime()
        val r = withContext(Dispatchers.Default) { runCatching { examiner.examine(still.picture, a.thing?.box ?: a.spot!!, a.thing?.kind, a.thing?.p ?: 0.0) } }
        r.onSuccess {
            exam = it
            DebugLog.add("look", "Looked at ${a.thing?.let { t -> "a " + t.title.lowercase() } ?: "a spot"}: ${it.name}, in ${(System.nanoTime() - t0) / 1_000_000} ms")
        }.onFailure {
            DebugLog.error("look", "A closer look failed", it)
            failed = "Something went wrong looking at this"
        }
    }
    val current by rememberUpdatedState(things)
    val tap: (Double, Double) -> Unit = { x, y ->
        val hit = current.orEmpty().filter { x >= it.box[0] && x <= it.box[2] && y >= it.box[1] && y <= it.box[3] }
            .minByOrNull { (it.box[2] - it.box[0]) * (it.box[3] - it.box[1]) }
        ask = if (hit != null) Ask(hit, null) else Ask(null, Spotter.around(x, y, still.picture.width, still.picture.height))
    }

    val picture: @Composable (Modifier) -> Unit = { m ->
        Box(
            m.background(androidx.compose.ui.graphics.Color.Black).testTag("still-picture").pointerInput(still) {
                detectTapGestures { p -> Fit(size.width.toFloat(), size.height.toFloat(), still.picture.width, still.picture.height).at(p)?.let { tap(it.first, it.second) } }
            },
        ) {
            Image(image, contentDescription = "The picture. Tap something in it to find out what it is.", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            val spot = ask?.spot?.let { listOf(Shown(SPOT, it, 0, exam?.group ?: "", exam?.name ?: "Here", exam?.findings?.firstOrNull()?.guesses?.firstOrNull()?.p ?: 0.0)) } ?: emptyList()
            // The spot has its name once there is one.
            val shown = things.orEmpty() + if (exam != null || spot.isEmpty()) spot else spot.map { Shown(SPOT, it.box, 0, "", "Looking", 0.0) }
            Boxes(shown, still.picture.width, still.picture.height, Modifier.fillMaxSize(), picked = ask?.thing?.id ?: if (ask?.spot != null) SPOT else null)
        }
    }
    val answer: @Composable (Modifier) -> Unit = { m ->
        Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)) {
            val e = exam
            when {
                failed != null -> Text(failed!!, color = C.text, fontSize = 16.sp)
                e != null -> Answer(e, still)
                else -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                    CircularProgressIndicator(color = C.accent, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(if (things == null) "Looking over the photo…" else "Taking a closer look…", color = C.muted, fontSize = 15.sp)
                }
            }
            if (exam != null) Text("Tap anything else in the picture to ask about that.", color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp))
        }
    }

    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        BackBar("What is this?", onClose)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    picture(Modifier.weight(1.3f).fillMaxHeight())
                    answer(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    picture(Modifier.fillMaxWidth().weight(1f))
                    answer(Modifier.fillMaxWidth().weight(0.95f))
                }
            }
        }
    }
}

private const val SPOT = -1

/** Sofas, beds and tables. */
private val UNDER = setOf(57, 59, 60)

@Composable
private fun Answer(e: Exam, still: Still) {
    val app = App.instance
    val context = LocalContext.current
    var kept by remember(e) { mutableStateOf(false) }
    val color = C.of(e.group)
    Text(e.name, color = C.text, fontSize = 23.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp, modifier = Modifier.testTag("answer"))
    e.findings.firstOrNull()?.guesses?.firstOrNull()?.takeIf { it.name == e.name }?.detail?.let {
        Text(it, color = C.muted, fontSize = 14.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    }
    if (e.edibleRisk) {
        Text("A suggestion, not an identification. Never eat, pick or treat something on the strength of it.", color = C.amber, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
    }
    e.plate?.let { PlateCard(it) }
    for (f in e.findings) {
        if (f.guesses.isEmpty()) continue
        Text(f.heading, color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        GuessList(f.guesses, color)
    }
    e.note?.let { Text(it, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp)) }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = {
                kept = true
                app.haptic()
                val guesses = e.findings.firstOrNull()?.guesses ?: emptyList<Guess>()
                val detail = e.plate?.text ?: guesses.firstOrNull { it.name == e.name }?.detail ?: ""
                app.io.execute {
                    runCatching { app.db.keep(e.name, detail, e.group, guesses, Examiner.jpeg(e.picture)) }.onFailure { DebugLog.error("kept", "Couldn't keep it", it) }
                    app.dataChanged()
                }
            },
            enabled = !kept,
            modifier = Modifier.weight(1f).height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent, disabledContainerColor = C.surface2, disabledContentColor = C.muted),
        ) {
            Icon(Ic.kept, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (kept) "Kept" else "Keep", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        OutlinedButton(
            onClick = { runCatching { Share.send(context, "spotsight.jpg", Examiner.jpeg(e.picture), "image/jpeg", e.name) } },
            modifier = Modifier.weight(1f).height(48.dp),
        ) { Text("Share picture", color = C.text, fontSize = 15.sp) }
    }
}

@Composable
private fun PlateCard(p: PlateResult) {
    Column(Modifier.padding(top = 12.dp)) {
        PlateGraphic(p.text, Formats.bandFor(p.region), big = true, yellow = p.profile == "UK")
        Column(Modifier.padding(top = 6.dp)) {
            val where = listOfNotNull(p.info?.county, p.info?.area).firstOrNull() ?: p.region
            where?.let { Text(it, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            if (p.registered.isNotEmpty()) Text(p.registered, color = C.muted, fontSize = 13.sp)
        }
    }
}
