package io.github.ndev.spotsight.spot

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.percent

/** Where a picture sits in a space it's fitted into with its shape kept. */
class Fit(w: Float, h: Float, pw: Int, ph: Int) {
    private val s = if (pw > 0 && ph > 0) minOf(w / pw, h / ph) else 1f
    val width = pw * s
    val height = ph * s
    val left = (w - width) / 2
    val top = (h - height) / 2

    fun rect(b: DoubleArray) = Rect(left + (b[0] * width).toFloat(), top + (b[1] * height).toFloat(), left + (b[2] * width).toFloat(), top + (b[3] * height).toFloat())

    /** A spot on the screen as fractions of the picture, or null outside it. */
    fun at(p: Offset): Pair<Double, Double>? {
        if (width <= 0 || height <= 0) return null
        val x = (p.x - left) / width.toDouble()
        val y = (p.y - top) / height.toDouble()
        return if (x in 0.0..1.0 && y in 0.0..1.0) x to y else null
    }
}

private class Pens {
    val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
}

/**
 * The boxes and names over a picture. Labels keep out of each other's way: the biggest things are named
 * first, and a name that would land on another moves below its box, inside it, or (last) isn't drawn.
 */
@Composable
fun Boxes(things: List<Shown>, frameW: Int, frameH: Int, modifier: Modifier, picked: Int? = null, debug: Boolean = false) {
    val pens = remember { Pens() }
    Canvas(modifier) {
        if (frameW == 0) return@Canvas
        val fit = Fit(size.width, size.height, frameW, frameH)
        pens.name.textSize = 14.sp.toPx()
        pens.small.textSize = 10.sp.toPx()
        val taken = ArrayList<Rect>()
        val order = things.sortedByDescending { (it.box[2] - it.box[0]) * (it.box[3] - it.box[1]) }
        for (t in order) {
            val c = C.of(t.group)
            frame(fit.rect(t.box), if (picked == null || picked == t.id) c else c.copy(alpha = 0.4f), picked == t.id)
        }
        for (t in order.sortedByDescending { it.id == picked }) {
            if (picked != null && picked != t.id) continue
            label(t, fit.rect(t.box), C.of(t.group), taken, pens)
            if (debug && t.debug.isNotEmpty()) {
                val r = fit.rect(t.box)
                pens.small.color = C.text.toArgb()
                pens.small.setShadowLayer(3f, 0f, 0f, android.graphics.Color.BLACK)
                drawContext.canvas.nativeCanvas.drawText(t.debug, r.left + 4.dp.toPx(), r.bottom - 5.dp.toPx(), pens.small)
            }
        }
    }
}

/** A thin outline with heavy corners: easy to see without hiding what's inside. */
private fun DrawScope.frame(r: Rect, c: Color, strong: Boolean) {
    val corner = 7.dp.toPx()
    drawRoundRect(Color.Black.copy(alpha = 0.35f), r.topLeft, r.size, CornerRadius(corner), style = Stroke(3.dp.toPx()))
    drawRoundRect(c.copy(alpha = c.alpha * 0.75f), r.topLeft, r.size, CornerRadius(corner), style = Stroke(1.5.dp.toPx()))
    val k = minOf(18.dp.toPx(), r.width * 0.28f, r.height * 0.28f)
    val w = (if (strong) 5.dp else 3.5.dp).toPx()
    for ((x, dx) in listOf(r.left to 1f, r.right to -1f)) for ((y, dy) in listOf(r.top to 1f, r.bottom to -1f)) {
        drawLine(c, Offset(x + dx * corner * 0.6f, y), Offset(x + dx * k, y), w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(c, Offset(x, y + dy * corner * 0.6f), Offset(x, y + dy * k), w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

private fun DrawScope.label(t: Shown, r: Rect, c: Color, taken: MutableList<Rect>, pens: Pens) {
    val pad = 7.dp.toPx()
    val h = 24.dp.toPx()
    val gap = 4.dp.toPx()
    // Nothing to say yet about a spot that's still being looked at.
    val sure = if (t.p > 0) " " + percent(t.p) else ""
    var name = t.title
    val most = size.width * 0.62f
    val sureW = pens.name.measureText(sure)
    while (name.length > 4 && pens.name.measureText(name) > most) name = name.dropLast(2).trimEnd() + "…"
    val nameW = pens.name.measureText(name)
    val plateW = t.plate?.let { pens.name.measureText(it) + pad * 2 + gap } ?: 0f
    val w = nameW + sureW + pad * 2 + plateW
    val x = r.left.coerceIn(0f, maxOf(0f, size.width - w))
    val spots = listOf(r.top - h - gap, r.bottom + gap, r.top + gap, r.bottom - h - gap)
    val y = spots.firstOrNull { yy ->
        yy >= 0 && yy + h <= size.height && taken.none { it.overlaps(Rect(x, yy, x + w, yy + h)) }
    } ?: return
    taken.add(Rect(x, y, x + w, y + h))
    val base = y + h / 2 - (pens.name.ascent() + pens.name.descent()) / 2
    val tag = nameW + sureW + pad * 2
    drawRoundRect(c, Offset(x, y), Size(tag, h), CornerRadius(6.dp.toPx()))
    val canvas = drawContext.canvas.nativeCanvas
    pens.name.color = 0xFF10130F.toInt()
    canvas.drawText(name, x + pad, base, pens.name)
    pens.name.color = 0xB010130F.toInt()
    canvas.drawText(sure, x + pad + nameW, base, pens.name)
    t.plate?.let {
        drawRoundRect(Color.White, Offset(x + tag + gap, y), Size(plateW - gap, h), CornerRadius(4.dp.toPx()))
        pens.name.color = 0xFF111111.toInt()
        canvas.drawText(it, x + tag + gap + pad, base, pens.name)
    }
}

/** Aim's square in the middle, with the rest of the picture dimmed. */
@Composable
fun AimSquare(frameW: Int, frameH: Int, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (frameW == 0) return@Canvas
        val fit = Fit(size.width, size.height, frameW, frameH)
        val sq = io.github.ndev.spotsight.core.things.Classifier.centre(frameW, frameH)
        val r = fit.rect(doubleArrayOf(sq[0] / frameW, sq[1] / frameH, (sq[0] + sq[2]) / frameW, (sq[1] + sq[3]) / frameH))
        val dim = Color.Black.copy(alpha = 0.38f)
        drawRect(dim, Offset(fit.left, fit.top), Size(fit.width, r.top - fit.top))
        drawRect(dim, Offset(fit.left, r.bottom), Size(fit.width, fit.top + fit.height - r.bottom))
        drawRect(dim, Offset(fit.left, r.top), Size(r.left - fit.left, r.height))
        drawRect(dim, Offset(r.right, r.top), Size(fit.left + fit.width - r.right, r.height))
        frame(r, color, strong = true)
    }
}
