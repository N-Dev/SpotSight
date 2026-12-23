package io.github.ndev.spotsight.debug

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.BuildConfig
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.data.Share
import io.github.ndev.spotsight.ui.C
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val ERROR = Regex("(?i)fail|couldn|error|exception|didn't|didn’t")

/** The debug log: what the app did, newest first, with filters, and ways to send it for a bug report. */
@Composable
fun DebugScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val version by DebugLog.version.collectAsState()
    var filter by rememberSaveable { mutableStateOf("all") }
    val entries = remember(version) { DebugLog.entries() }
    val cats = remember(entries) { entries.map { it.cat }.distinct().sorted() }
    val shown = remember(entries, filter) {
        entries.asReversed().filter {
            when (filter) {
                "all" -> true
                "problems" -> ERROR.containsMatchIn(it.msg)
                else -> it.cat == filter
            }
        }
    }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = C.text) }
            Text("Debug log", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                copy(context, "SpotSight diagnostics", diagnostics(context))
            }) { Text("Copy", color = C.accent) }
            TextButton(onClick = {
                runCatching { Share.send(context, "spotsight-diagnostics.txt", diagnostics(context).toByteArray(), "text/plain", "SpotSight diagnostics") }
            }) { Text("Share", color = C.accent) }
            TextButton(onClick = { DebugLog.clear() }) { Text("Clear", color = C.muted) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("all", "problems") + cats) { c ->
                val on = c == filter
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) C.text else C.surface2).clickable { filter = c }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        when (c) {
                            "all" -> "All"
                            "problems" -> "Problems"
                            else -> c.replaceFirstChar { it.uppercase() }
                        },
                        color = if (on) C.bg else C.muted, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Text(
            "Kept in memory only (the last 1,000 lines). Copy or Share sends it with the phone’s details, for a bug report. It has the names of things you tapped, but no pictures and no number plates.",
            color = C.muted, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (shown.isEmpty()) {
            Text("Nothing yet.", color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            items(shown) { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(DebugLog.time(e.t).substring(0, 8), color = C.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 6.dp))
                    Text(
                        "[${e.cat}] ${e.msg}",
                        color = if (ERROR.containsMatchIn(e.msg)) C.red else C.text,
                        fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp,
                    )
                }
            }
        }
    }
}

fun copy(context: Context, label: String, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        // Android 13 and later show their own confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

/** Everything useful for a bug report: the app, the phone, how the AI is running, the settings and the log. */
fun diagnostics(context: Context): String {
    val app = App.instance
    val e = app.engine
    val am = context.getSystemService(ActivityManager::class.java)
    val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
    return buildString {
        appendLine("SpotSight ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}${if (BuildConfig.DEBUG) ", debug" else ""})")
        appendLine("Report made ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))}")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val soc = if (Build.VERSION.SDK_INT >= 31) " · ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else ""
        appendLine("Processor: ${e.cores} cores, ${Build.SUPPORTED_ABIS.joinToString()}$soc")
        appendLine("Memory: ${mem.totalMem / 1_048_576} MB, ${mem.availMem / 1_048_576} MB free${if (mem.lowMemory) " (low)" else ""}")
        appendLine("Now: ${runCatching { readHealth(context).text() }.getOrDefault("?")}")
        appendLine()
        val p = app.prefs
        appendLine("AI engine: accelerator ${p.accel}, threads ${if (p.threads == 0) "auto (${e.defaultThreads})" else p.threads}")
        appendLine("Speed test picks: ${p.tuned.ifEmpty { "none yet" }}")
        for (m in Model.entries) appendLine("  ${m.label}: ${e.configFor(m).label}${if (e.isLoaded(m)) " · loaded" else ""}")
        e.notice.value?.let { appendLine("Notice: $it") }
        appendLine()
        val cam = app.camera
        val z = cam.zoom.value
        appendLine("Camera: ${"%.1f".format(cam.cameraFps.value)} fps; zoom ${z?.let { "%.1f× (%.1f× to %.1f×)".format(it.ratio, it.min, it.max) } ?: "?"}")
        val u = app.spotter.ui.value
        appendLine(
            if (u.ready) "Spotting: %.1f fps, find %.0f ms (%s), look %.0f ms (%s), frame %d×%d, %d frames".format(u.fps, u.msFind, u.finder, u.msLook, u.lookedAt, u.frameW, u.frameH, u.frames)
            else "Spotting: not started",
        )
        appendLine()
        appendLine("Settings:")
        for ((k, v) in p.all()) appendLine("  $k = $v")
        appendLine()
        appendLine("Log:")
        append(DebugLog.text())
    }
}
