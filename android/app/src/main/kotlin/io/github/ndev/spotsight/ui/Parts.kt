package io.github.ndev.spotsight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.core.things.Guess

/** "62%", or "<1%". */
fun percent(p: Double): String = if (p < 0.01) "<1%" else "${Math.round(p * 100).coerceAtMost(99)}%"

/** Answers with how likely each is, as a bar behind the name: the first stands out. */
@Composable
fun GuessList(guesses: List<Guess>, color: Color, modifier: Modifier = Modifier, tight: Boolean = false) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        guesses.forEachIndexed { i, g ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.surface2)) {
                Box(Modifier.matchParentSize()) {
                    Box(Modifier.fillMaxWidth(g.p.toFloat().coerceIn(0.01f, 1f)).fillMaxHeight().background(color.copy(alpha = if (i == 0) 0.34f else 0.16f)))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (tight) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(g.name, color = C.text, fontSize = 15.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        g.detail?.let { Text(it, color = C.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    Text(percent(g.p), color = if (i == 0) C.text else C.muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

@Composable
fun RoundButton(icon: ImageVector, description: String, on: Boolean = false, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.padding(start = 6.dp).size(44.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (on) C.accent else Color(0xA6131719), contentColor = if (on) C.onAccent else C.text),
    ) { Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp)) }
}

/** The top of a page that's gone into, with a way back. */
@Composable
fun BackBar(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = C.text) }
        Text(title, color = C.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        end()
    }
}

/** A row that opens another page. */
@Composable
fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = C.muted)
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.surface,
        title = { Text(title, color = C.text) },
        text = { Text(text, color = C.muted) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action, color = C.red, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.muted) } },
    )
}
