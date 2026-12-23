package io.github.ndev.spotsight.settings

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import io.github.ndev.spotsight.debug.DebugLog
import io.github.ndev.spotsight.debug.DebugScreen
import io.github.ndev.spotsight.debug.copy
import io.github.ndev.spotsight.debug.diagnostics
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.BuildConfig
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.ai.SpeedResult
import io.github.ndev.spotsight.ai.SpeedTest
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.Card
import io.github.ndev.spotsight.ui.Confirm
import io.github.ndev.spotsight.ui.NavRow
import io.github.ndev.spotsight.ui.SectionTitle
import io.github.ndev.spotsight.ui.Segmented
import io.github.ndev.spotsight.ui.SettingRow
import io.github.ndev.spotsight.ui.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TNUM = TextStyle(fontFeatureSettings = "tnum")

private const val RELEASES = "https://github.com/N-Dev/SpotSight/releases/latest"

@Composable
fun SettingsScreen() {
    val app = App.instance
    val p = app.prefs
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    val update by app.updates.available.collectAsState()
    val checking by app.updates.checking.collectAsState()
    val logVersion by DebugLog.version.collectAsState()

    if (page == "log") {
        DebugScreen(onClose = { page = "" })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("Settings", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 12.dp))

        update?.let { u ->
            Card(Modifier.padding(top = 12.dp)) {
                Text("SpotSight ${u.version} is out", color = C.sky, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "You have ${BuildConfig.VERSION_NAME}. Download it, then open the file to install it over this one. What you’ve kept stays.",
                    color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { open(context, u.apk) }, colors = ButtonDefaults.buttonColors(containerColor = C.sky, contentColor = C.bg)) {
                        Text("Download", fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { open(context, u.page) }) { Text("What’s new", color = C.sky) }
                }
            }
        }

        SectionTitle("SPOTTING")
        Card {
            SettingRow("Sensitivity", "Higher finds smaller and half-hidden things, and gets more of them wrong.") {
                Segmented(listOf("low" to "Low", "medium" to "Medium", "high" to "High"), p.sensitivity) { p.sensitivity = it }
            }
            SettingRow("Finder", "Standard finds more. Light is quicker and cooler. Auto uses Standard unless this phone can’t keep up with it.") {
                Segmented(listOf("auto" to "Auto", "tiny" to "Standard", "nano" to "Light"), p.finder) { p.finder = it }
            }
            SwitchRow(
                "Focus far away",
                "Holds the focus at a distance, for spotting through a window or across a field. You can also press and hold on the picture to focus on one spot.",
                checked = p.focusFar,
            ) { p.focusFar = it }
        }

        SectionTitle("PRIVACY")
        Card {
            Text(
                "Everything is recognised on this phone. The camera picture is looked at and thrown away, and nothing is saved unless you tap Keep. " +
                    "People are only ever labelled “Person”. The only thing SpotSight asks the internet is whether there’s an update, once a day. You can turn that off below.",
                color = C.muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            OutlinedButton(onClick = { clearing = true }, modifier = Modifier.padding(top = 10.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = C.red)) { Text("Delete everything kept") }
        }

        SectionTitle("AI ENGINE")
        EngineSettings()

        SectionTitle("DEVELOPER")
        Card {
            SwitchRow("Debug mode", "Shows how long each step takes and what each AI model is doing, on the camera.", checked = p.debug) {
                p.debug = it
                DebugLog.add("app", "Debug mode ${if (it) "on" else "off"}")
            }
            val lines = remember(logVersion) { DebugLog.entries().size }
            NavRow("Debug log", "$lines line${if (lines == 1) "" else "s"}: what the app did, for a bug report.") { page = "log" }
            TextButton(onClick = { copy(context, "SpotSight diagnostics", diagnostics(context)) }) { Text("Copy diagnostics", color = C.accent) }
        }

        SectionTitle("ABOUT")
        Card {
            Text("SpotSight ${BuildConfig.VERSION_NAME}", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(CREDITS, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
            SwitchRow("Check for updates", "Once a day, asks GitHub whether there’s a newer SpotSight. Nothing else is sent.", checked = p.updateCheck) {
                p.updateCheck = it
                if (it) app.updates.checkIfDue()
            }
            Row(Modifier.padding(top = 2.dp)) {
                TextButton(
                    onClick = {
                        val main = ContextCompat.getMainExecutor(context)
                        app.updates.check { r ->
                            main.execute {
                                val msg = r.fold({ rel -> if (rel != null) "SpotSight ${rel.version} is out" else "You have the latest version" }, { "Couldn’t check: ${it.message}" })
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !checking,
                ) { Text(if (checking) "Checking…" else "Check now", color = C.accent) }
                TextButton(onClick = { open(context, RELEASES) }) { Text("All releases", color = C.accent) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (clearing) {
        Confirm("Delete everything kept?", "Every picture and name you’ve kept is removed from this phone. This can’t be undone.", "Delete", onDismiss = { clearing = false }) {
            app.io.execute {
                app.db.clear()
                app.dataChanged()
            }
        }
    }
}

private const val CREDITS = "Finder: YOLOX (Megvii, Apache 2.0). Plates: open-image-models and fast-plate-ocr (MIT). " +
    "Exact kinds and dog breeds: MobileNetV4 trained on ImageNet-12k by Ross Wightman (Apache 2.0), with names from WordNet (Princeton University). " +
    "Plants, birds and wildlife: HieraDet by the Birder project (Apache 2.0), trained on iNaturalist 2021. Runtime: ONNX Runtime (MIT)."

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Composable
private fun EngineSettings() {
    val app = App.instance
    val p = app.prefs
    val engine = app.engine
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf<SpeedTest?>(null) }
    var progress by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SpeedResult>?>(null) }
    DisposableEffect(Unit) { onDispose { running?.cancelled = true } }

    Card {
        SettingRow(
            "Accelerator",
            when (p.accel) {
                "auto" -> if (p.tuned.isEmpty()) "Auto uses the CPU until you run the speed test below, then the fastest setup it found for each model." else "Auto uses the fastest setup the speed test found for each model."
                "CPU" -> "ONNX Runtime’s own CPU code."
                "XNNPACK" -> "XNNPACK: CPU code tuned for phone processors. Often the fastest. (Some models always use the CPU.)"
                else -> "NNAPI: Android’s route to the phone’s AI chip or graphics. Fast on some phones, slow or unavailable on others. (Some models always use the CPU.)"
            },
        ) {
            Segmented(listOf("auto" to "Auto", "CPU" to "CPU", "XNNPACK" to "XNNPACK", "NNAPI" to "NNAPI"), p.accel) { p.accel = it }
        }
        val threadOptions = listOf(0, 2, 4, 6, 8).filter { it == 0 || it <= engine.cores }
        SettingRow("CPU threads", "This phone has ${engine.cores} cores. More threads are faster up to a point, then just warmer.") {
            Segmented(threadOptions.map { it.toString() to if (it == 0) "Auto" else "$it" }, p.threads.toString()) { p.threads = it.toInt() }
        }
        Text("Running now", color = C.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        for (m in Model.entries) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(m.label, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Text(engine.configFor(m).label, color = C.text, fontSize = 12.5.sp)
            }
        }
        HorizontalDivider(color = C.line, modifier = Modifier.padding(vertical = 12.dp))
        Text("Speed test", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Tries every setup on a sample photo, checks the answers are still right, and times it. Takes a minute or two; keep the app open.",
            color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        val test = running
        if (test != null) {
            LinearProgressIndicator(color = C.accent, trackColor = C.surface2, modifier = Modifier.fillMaxWidth())
            Text(progress, color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            TextButton(onClick = { test.cancelled = true }) { Text("Stop", color = C.red) }
        } else {
            Button(
                onClick = {
                    val t = SpeedTest(app)
                    running = t
                    results = null
                    scope.launch {
                        val r = withContext(Dispatchers.Default) {
                            runCatching { t.run(Model.entries) { msg -> progress = msg } }.getOrElse { e ->
                                progress = "The test failed: ${e.message}"
                                emptyList()
                            }
                        }
                        results = r
                        running = null
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.bg),
            ) { Text("Test this phone’s speed", fontWeight = FontWeight.Bold) }
        }
        results?.let { r ->
            if (r.isEmpty()) {
                Text(progress.ifEmpty { "Stopped." }, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
            } else {
                SpeedResults(r)
                Button(
                    onClick = {
                        SpeedTest(app).useFastest(r)
                        Toast.makeText(context, "Using the fastest setup for each model", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.padding(top = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.bg),
                ) { Text("Use the fastest", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun SpeedResults(results: List<SpeedResult>) {
    for ((m, rows) in results.groupBy { it.model }) {
        val best = rows.filter { it.ok && it.ms != null }.minByOrNull { it.ms!! }
        Text(m.label, color = C.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
        for (r in rows) {
            val isBest = r === best
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.cfg.label, color = if (isBest) C.accent else C.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Text(
                    when {
                        r.ms == null -> r.note ?: "failed"
                        !r.ok -> "%.0f ms · %s".format(r.ms, r.note ?: "wrong results")
                        else -> "%.0f ms".format(r.ms)
                    },
                    color = if (isBest) C.accent else if (r.ok) C.text else C.amber,
                    fontSize = 12.5.sp, style = TNUM, textAlign = TextAlign.End,
                    fontWeight = if (isBest) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}
