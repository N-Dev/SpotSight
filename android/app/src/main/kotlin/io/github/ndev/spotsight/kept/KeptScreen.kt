package io.github.ndev.spotsight.kept

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.data.KeptRow
import io.github.ndev.spotsight.data.Share
import io.github.ndev.spotsight.ui.BackBar
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.Confirm
import io.github.ndev.spotsight.ui.GuessList
import io.github.ndev.spotsight.ui.Ic
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy")
private val WHEN = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm")

private fun local(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())

private fun dayName(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DAY.format(d)
    }
}

/** What's been kept, by day. */
@Composable
fun KeptScreen() {
    val app = App.instance
    val version by app.dataVersion.collectAsState()
    val rows by produceState<List<KeptRow>?>(null, version) { value = withContext(app.ioDispatcher) { runCatching { app.db.kept() }.getOrDefault(emptyList()) } }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val all = rows ?: return
    val shownRow = open?.let { id -> all.firstOrNull { it.id == id } }
    if (shownRow != null) {
        Detail(shownRow) { open = null }
        return
    }
    val found = remember(all, search) { all.filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) || it.detail.contains(search.trim(), ignoreCase = true) } }
    val days = remember(found) { found.groupBy { local(it.time).toLocalDate() } }

    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
            Text("Kept", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (all.isNotEmpty()) Text("${all.size} thing${if (all.size == 1) "" else "s"}, on this phone only", color = C.muted, fontSize = 13.5.sp)
        }
        if (all.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(36.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Icon(Ic.kept, contentDescription = null, tint = C.muted, modifier = Modifier.size(38.dp))
                Spacer(Modifier.height(12.dp))
                Text("Nothing kept yet", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Tap something in the camera picture, then Keep, to save it here with its picture.", color = C.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
            return@Column
        }
        if (all.size > 8) {
            OutlinedTextField(
                search, { search = it }, singleLine = true, placeholder = { Text("Search", color = C.muted) }, shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.accent, unfocusedBorderColor = C.line2, cursorColor = C.accent),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for ((day, list) in days) {
                item(key = "day-$day", span = { GridItemSpan(maxLineSpan) }) {
                    Text(dayName(day), color = C.muted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
                }
                items(list, key = { it.id }) { r -> Tile(r) { open = r.id } }
            }
        }
        if (found.isEmpty()) Text("Nothing kept matches that.", color = C.muted, modifier = Modifier.padding(20.dp))
    }
}

/** The kept picture, loaded when it scrolls into view. */
@Composable
private fun rememberPicture(id: Long): ImageBitmap? {
    val app = App.instance
    val b by produceState<ImageBitmap?>(null, id) {
        value = withContext(app.ioDispatcher) { runCatching { app.db.picture(id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }.getOrNull() }
    }
    return b
}

@Composable
private fun Tile(r: KeptRow, onClick: () -> Unit) {
    Column(Modifier.testTag("kept-tile").clip(RoundedCornerShape(16.dp)).background(C.surface).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.15f).background(C.surface2)) {
            rememberPicture(r.id)?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Text(r.name, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.detail.ifEmpty { "%02d:%02d".format(local(r.time).hour, local(r.time).minute) }, color = C.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Detail(r: KeptRow, onClose: () -> Unit) {
    val app = App.instance
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        BackBar(r.name, onClose)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            rememberPicture(r.id)?.let {
                Image(it, contentDescription = r.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(C.surface))
            }
            if (r.detail.isNotEmpty()) Text(r.detail, color = C.text, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
            Text(WHEN.format(local(r.time)), color = C.muted, fontSize = 13.5.sp, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
            GuessList(r.guesses, C.of(r.group))
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        app.io.execute {
                            val b = app.db.picture(r.id) ?: return@execute
                            app.mainExecutor(context) { runCatching { Share.send(context, "spotsight.jpg", b, "image/jpeg", r.name) } }
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) { Text("Share picture", color = C.text) }
                OutlinedButton(onClick = { sure = true }, modifier = Modifier.weight(1f).height(48.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = C.red)) { Text("Delete") }
            }
        }
    }
    if (sure) {
        Confirm("Delete this?", "The picture and what it was called are removed from this phone.", "Delete", onDismiss = { sure = false }) {
            onClose()
            app.io.execute {
                app.db.delete(r.id)
                app.dataChanged()
            }
        }
    }
}

private fun App.mainExecutor(context: android.content.Context, f: () -> Unit) = androidx.core.content.ContextCompat.getMainExecutor(context).execute(f)
