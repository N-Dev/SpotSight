package io.github.ndev.spotsight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The app's colours. Things are boxed in their group's colour, so a busy picture can be read at a glance. */
object C {
    val bg = Color(0xFF090B0C)
    val surface = Color(0xFF131719)
    val surface2 = Color(0xFF1C2225)
    val line = Color(0x14FFFFFF)
    val line2 = Color(0x26FFFFFF)
    val text = Color(0xFFF1F4F2)
    val muted = Color(0xFF95A09B)
    val accent = Color(0xFFFFD84D)
    val onAccent = Color(0xFF231B00)
    val sky = Color(0xFF6CB8FF)
    val amber = Color(0xFFFFB454)
    val red = Color(0xFFFF7B72)

    val people = Color(0xFFFF9DBF)
    val vehicles = Color(0xFF6CB8FF)
    val animals = Color(0xFFFFA45C)
    val home = Color(0xFF7EE2A8)
    val out = Color(0xFFC3B1FF)
    val nature = Color(0xFFB5E550)

    /** The colour for a group in the menu. */
    fun of(group: String): Color = when (group) {
        "people" -> people
        "vehicles" -> vehicles
        "animals" -> animals
        "home" -> home
        "out" -> out
        "nature" -> nature
        else -> accent
    }
}

@Composable
fun SpotSightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = C.onAccent,
            secondary = C.sky,
            tertiary = C.amber,
            background = C.bg,
            onBackground = C.text,
            surface = C.surface,
            onSurface = C.text,
            surfaceVariant = C.surface2,
            onSurfaceVariant = C.muted,
            surfaceContainer = C.surface,
            surfaceContainerHigh = C.surface2,
            surfaceContainerLow = C.surface,
            outline = C.line2,
            outlineVariant = C.line,
            error = C.red,
            secondaryContainer = Color(0xFF3A3115),
            onSecondaryContainer = C.accent,
        ),
        content = content,
    )
}

/** A few icons drawn here rather than pulling in the whole extended icon set. */
object Ic {
    private fun icon(name: String, stroke: Boolean = false, build: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (stroke) {
                path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = build)
            } else {
                path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd, pathBuilder = build)
            }
        }.build()

    /** A box round something: the live view. */
    val spot: ImageVector = icon("spot", stroke = true) {
        moveTo(3.5f, 8f); lineTo(3.5f, 3.5f); lineTo(8f, 3.5f)
        moveTo(16f, 3.5f); lineTo(20.5f, 3.5f); lineTo(20.5f, 8f)
        moveTo(20.5f, 16f); lineTo(20.5f, 20.5f); lineTo(16f, 20.5f)
        moveTo(8f, 20.5f); lineTo(3.5f, 20.5f); lineTo(3.5f, 16f)
        moveTo(15f, 12f); arcTo(3f, 3f, 0f, true, true, 14.99f, 11.8f)
    }

    /** Ticks in a list: what to spot. */
    val choose: ImageVector = icon("choose", stroke = true) {
        moveTo(3.5f, 6.5f); lineTo(5.2f, 8.2f); lineTo(8.2f, 4.8f)
        moveTo(3.5f, 16.5f); lineTo(5.2f, 18.2f); lineTo(8.2f, 14.8f)
        moveTo(12f, 6.5f); lineTo(20.5f, 6.5f)
        moveTo(12f, 16.5f); lineTo(20.5f, 16.5f)
    }

    val kept: ImageVector = icon("kept", stroke = true) {
        moveTo(6.5f, 3.5f); lineTo(17.5f, 3.5f); lineTo(17.5f, 20.5f); lineTo(12f, 16.2f); lineTo(6.5f, 20.5f); close()
    }

    val aim: ImageVector = icon("aim", stroke = true) {
        moveTo(18.5f, 12f); arcTo(6.5f, 6.5f, 0f, true, true, 18.49f, 11.8f)
        moveTo(12f, 2.5f); lineTo(12f, 7f)
        moveTo(12f, 17f); lineTo(12f, 21.5f)
        moveTo(2.5f, 12f); lineTo(7f, 12f)
        moveTo(17f, 12f); lineTo(21.5f, 12f)
    }

    val torch: ImageVector = icon("torch") {
        moveTo(13f, 2f); lineTo(5f, 13.5f); lineTo(11f, 13.5f); lineTo(10f, 22f); lineTo(19f, 10f); lineTo(13f, 10f); close()
    }

    val photo: ImageVector = icon("photo", stroke = true) {
        moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close()
        moveTo(4.5f, 17f); lineTo(9.5f, 11.5f); lineTo(13f, 15f); lineTo(15.5f, 12.5f); lineTo(19.5f, 17f)
        moveTo(15.5f, 9.3f); arcTo(1.3f, 1.3f, 0f, true, true, 15.49f, 9.3f)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(C.surface)
            .border(1.dp, C.line, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) { content() }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp), color = C.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
}

/** A row of choices, one selected. */
@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(C.surface2)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) C.text else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) C.bg else C.muted, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

/** A setting: title, explanation, and a control underneath (or a switch at the side). */
@Composable
fun SettingRow(title: String, sub: String? = null, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(title, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (sub != null) Text(sub, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(8.dp))
        control()
    }
}

@Composable
fun SwitchRow(title: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.accent, checkedThumbColor = C.onAccent))
    }
}

/** A pill-shaped label, for the status over the camera picture. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, dot: Color? = null, color: Color = C.text, background: Color = Color(0xB3141821)) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(1.dp, C.line, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(50)).background(dot))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = color, fontSize = 12.5.sp, maxLines = 1)
    }
}

/** A plate drawn like a real one: blue band with the country code, black characters on white or yellow. */
@Composable
fun PlateGraphic(text: String, band: String, modifier: Modifier = Modifier, big: Boolean = false, yellow: Boolean = false) {
    val h = if (big) 56.dp else 30.dp
    Row(
        modifier
            .height(h)
            .clip(RoundedCornerShape(if (big) 8.dp else 5.dp))
            .background(if (yellow) Color(0xFFF8D548) else Color.White)
            .border(1.5.dp, Color(0xFF1B1B1B), RoundedCornerShape(if (big) 8.dp else 5.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (band.isNotEmpty()) {
            Box(Modifier.width(if (big) 30.dp else 17.dp).height(h).background(Color(0xFF1F4BB8)), contentAlignment = Alignment.BottomCenter) {
                Text(band, color = Color.White, fontSize = if (big) 11.sp else 7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = if (big) 6.dp else 3.dp))
            }
        }
        Text(
            text,
            color = Color(0xFF111111),
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = if (big) 30.sp else 16.sp,
            letterSpacing = if (big) 1.5.sp else 0.5.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = if (big) 14.dp else 7.dp),
        )
    }
}
