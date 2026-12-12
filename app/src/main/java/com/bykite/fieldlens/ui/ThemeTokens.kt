package com.bykite.fieldlens.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.Instrument
import com.bykite.fieldlens.rfengine.RfPhysicsEngine
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.util.Locale
import kotlin.math.abs

internal object Ink {
    val canvas = Color(0xFF0B1018)
    val panel = Color(0xF9131B26)
    val surface = Color(0xFF1A2533)
    val elevated = Color(0xFF223043)
    val line = Color(0xFF354658)
    val grid = Color(0xFF42566D)
    val white = Color(0xFFF1F5F9)
    val soft = Color(0xFFB3C2D3)
    val muted = Color(0xFF91A4BA)
    val cyan = Color(0xFF43D9FF)
    val amber = Color(0xFFFFBC57)
    val pass = Color(0xFF56D9A2)
    val fault = Color(0xFFFF716C)
    val selected = Color(0xFF153F51)
}

internal object Type {
    val reading = 34.sp
    val title = 30.sp
    val section = 23.sp
    val body = 20.sp
    val label = 19.sp
    val small = 17.sp
    val tick = 16.sp
}

internal val keyShape = RoundedCornerShape(8.dp)
internal val wellShape = RoundedCornerShape(12.dp)
internal val shellShape = RoundedCornerShape(24.dp)
internal val gap = Arrangement.spacedBy(8.dp)
internal val tight = Arrangement.spacedBy(4.dp)
internal val spectrum = List(256) { i ->
    val c = RfPhysicsEngine.thermalColor(i / 255f)
    Color(c[0], c[1], c[2])
}

internal fun Float.fmt(digits: Int = 1): String =
    String.format(Locale.US, "%.${digits}f", if (this == 0f) 0f else this)

internal fun Float.delta(): String = if (abs(this) < 0.05f) "0.0"
    else String.format(Locale.US, "%+.1f", this)

@Composable
internal fun Label(
    text: String,
    color: Color,
    size: TextUnit,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    strong: Boolean = false,
    align: TextAlign = TextAlign.Start,
    lines: Int = 1,
) {
    Text(text, modifier = modifier, color = color, fontSize = size, lineHeight = size * 1.26f,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Panel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(shellShape).background(Ink.panel).padding(22.dp), gap, content = content)
}

@Composable
internal fun Rule() = Spacer(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))

@Composable
internal fun Key(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    primary: Boolean = false,
    description: String = label,
    graphic: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val hover by interaction.collectIsHoveredAsState()
    val fill by animateColorAsState(when {
        down -> if (primary) Ink.white else Ink.line
        primary -> Ink.cyan
        active -> Ink.selected
        hover -> Ink.elevated
        else -> Ink.surface
    }, tween(if (down) 90 else 150), label = "key")
    Row(modifier.heightIn(min = 50.dp).clip(keyShape).background(fill)
        .semantics {
            if (description != label) contentDescription = description
            selected = active
        }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        graphic?.invoke()
        Label(label, if (primary) Ink.canvas else if (active) Ink.cyan else Ink.white,
            Type.label, strong = active || primary)
    }
}

@Composable
internal fun WindowKey(panel: Instrument) {
    val navigator = LocalSpatialNavigator.current
    Key(panel.title, active = panel.mounted,
        description = (if (panel.mounted) "关闭" else "打开") + panel.title) { panel.toggle(navigator) }
}

@Composable
internal fun StepKey(increase: Boolean, name: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(keyShape).background(Ink.surface)
        .semantics { contentDescription = (if (increase) "增加" else "减少") + name }
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(18.dp)) {
            drawLine(Ink.white, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
            if (increase) drawLine(Ink.white, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx())
        }
    }
}
