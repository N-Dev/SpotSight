package io.github.ndev.spotsight.choose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.Node
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.core.things.Tick
import io.github.ndev.spotsight.ui.BackBar
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.Card

/** The groups from the top of the menu down to this one (without the top). */
private fun path(id: String, from: Node = Menu.root): List<Node>? {
    if (from.id == id) return listOf(from)
    for (c in from.children) path(id, c)?.let { return listOf(from) + it }
    return null
}

/** What to spot: groups that open into more groups, with a tick for everything in them. */
@Composable
fun ChooseScreen() {
    val prefs = App.instance.prefs
    var at by rememberSaveable { mutableStateOf(Menu.root.id) }
    val here = path(at) ?: listOf(Menu.root)
    val node = here.last()
    val picks = prefs.picks
    val up = { at = here.getOrNull(here.size - 2)?.id ?: Menu.root.id }
    BackHandler(enabled = here.size > 1, onBack = up)

    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        if (here.size == 1) {
            Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                Text("What to spot", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(summary(picks), color = C.muted, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp))
            }
        } else {
            BackBar(node.label, up) {
                if (node.kinds.isNotEmpty()) {
                    TextButton(onClick = { prefs.picks = picks.only(node) }) { Text("Only these", color = C.accent, fontWeight = FontWeight.Bold) }
                }
            }
        }
        key(node.id) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                val things = node.children.filter { it.specialist == null }
                val deeper = node.children.filter { it.specialist != null }
                if (things.isNotEmpty()) {
                    Card {
                        // The whole group, in one tick.
                        TickRow(if (node === Menu.root) "Everything" else "All ${node.label.lowercase()}", counted(node, picks), picks.tick(node), bold = true, tag = "all") { prefs.picks = picks.toggle(node) }
                        things.forEach { n ->
                            HorizontalDivider(color = C.line)
                            if (n.children.isEmpty()) {
                                TickRow(n.label, null, picks.tick(n), tag = n.id) { prefs.picks = picks.toggle(n) }
                            } else {
                                GroupRow(n, picks, onTick = { prefs.picks = picks.toggle(n) }) { at = n.id }
                            }
                        }
                    }
                }
                if (deeper.isNotEmpty()) {
                    Text("LOOK CLOSER", color = C.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
                    Card {
                        deeper.forEachIndexed { i, n ->
                            if (i > 0) HorizontalDivider(color = C.line)
                            SpecialistRow(n.specialist!!, picks) { prefs.picks = picks.toggle(n) }
                        }
                    }
                    Text(
                        "Each of these runs another AI model while it’s ticked, which uses more battery. None of them needs the internet.",
                        color = C.muted, fontSize = 12.5.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun summary(p: Picks): String {
    val extra = if (p.active.isEmpty()) "" else ", looking closer at " + p.active.joinToString(" and ") { it.label.lowercase() }
    return p.summary() + extra
}

private fun counted(n: Node, p: Picks): String {
    val on = n.kinds.count { p.has(it.coco) }
    return if (on == n.kinds.size) "$on thing${if (on == 1) "" else "s"}" else "$on of ${n.kinds.size}"
}

private fun Tick.state() = when (this) {
    Tick.ON -> ToggleableState.On
    Tick.OFF -> ToggleableState.Off
    Tick.SOME -> ToggleableState.Indeterminate
}

@Composable
private fun Tickbox(t: Tick, label: String, color: Color = C.accent, onClick: (() -> Unit)?) {
    TriStateCheckbox(
        state = t.state(), onClick = onClick,
        colors = CheckboxDefaults.colors(checkedColor = color, checkmarkColor = C.onAccent, uncheckedColor = C.muted),
        modifier = if (onClick != null) Modifier.semantics { contentDescription = label } else Modifier.size(48.dp),
    )
}

@Composable
private fun TickRow(label: String, sub: String?, t: Tick, bold: Boolean = false, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("pick-$tag").clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Tickbox(t, label, onClick = null)
        Text(label, color = C.text, fontSize = 16.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        sub?.let { Text(it, color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp)) }
    }
}

/** A group: its box ticks all of it, the rest of the row opens it. */
@Composable
private fun GroupRow(n: Node, p: Picks, onTick: () -> Unit, onOpen: () -> Unit) {
    val only = n.kinds.isEmpty()
    Row(Modifier.fillMaxWidth().testTag("open-${n.id}").clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        // Specialists are ticked one by one, never as a group.
        if (only) Spacer(Modifier.width(48.dp)) else Tickbox(p.tick(n), "All ${n.label.lowercase()}", onClick = onTick)
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(C.of(path(n.id)?.getOrNull(1)?.id ?: "")))
                Spacer(Modifier.width(8.dp))
                Text(n.label, color = C.text, fontSize = 16.sp)
            }
            val closer = n.specialists.filter { p.has(it) }.joinToString { it.label.lowercase() }
            val sub = listOf(if (only) (if (closer.isEmpty()) "Exact kinds, plants and wildlife" else "") else counted(n, p), if (closer.isEmpty()) "" else "+ $closer").filter { it.isNotEmpty() }.joinToString(" ")
            Text(sub, color = if (closer.isEmpty()) C.muted else C.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 1.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open", tint = C.muted, modifier = Modifier.padding(end = 4.dp))
    }
}

@Composable
private fun SpecialistRow(s: Specialist, p: Picks, onClick: () -> Unit) {
    val on = p.has(s)
    Row(Modifier.fillMaxWidth().testTag("pick-${s.key}").clickable(onClick = onClick), verticalAlignment = Alignment.Top) {
        Tickbox(if (on) Tick.ON else Tick.OFF, s.label, onClick = null)
        Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 12.dp, end = 6.dp)) {
            Text(s.label, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(s.about, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
            if (on && !p.useful(s)) {
                val need = when (s) {
                    Specialist.BREEDS -> "Dog"
                    Specialist.BIRDS -> "Bird"
                    else -> "a car, van, bus or motorbike"
                }
                Text("Tick $need too, or there’s nothing for this to look at.", color = C.amber, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
