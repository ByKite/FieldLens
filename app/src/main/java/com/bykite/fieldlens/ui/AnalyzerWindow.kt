package com.bykite.fieldlens.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.rfengine.*
import kotlin.math.*

@Composable
fun AnalyzerWindow(modifier: Modifier = Modifier) {
    val state = FieldLensStore.uiState.collectAsState()
    val live by remember { derivedStateOf { state.value.result } }
    val reference by remember { derivedStateOf { state.value.reference } }
    var smith by remember { mutableStateOf(false) }
    if (live.lesson != null) return LessonAnalyzer(state.value, modifier)
    val p = live.params
    val m = live.metrics
    Panel(modifier) {
        Row(horizontalArrangement = tight, verticalAlignment = Alignment.CenterVertically) {
            Label(if (smith) "阻抗分析" else "辐射方向图", Ink.white, Type.title, Modifier.weight(1f), strong = true)
            Key("剖面", active = !smith) { smith = false }
            Key("Smith", active = smith) { smith = true }
        }
        if (smith) {
            Label("独立 RLC 示例   ·   50 Ω   /   ${p.frequencyGhz.fmt(3)} GHz   /   ${live.smithCurve.size} 点", Ink.amber, Type.body)
            SmithPlot(live.smithCurve, Modifier.fillMaxWidth().weight(1f))
            SmithReadout(live)
        } else {
            val db = p.scaleMode == ScaleMode.LOG_DB
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Label("HPBW", Ink.soft, Type.label, mono = true)
                Legend("Ⅰ  ${m.hpbwEPlaneDeg.fmt(0)}°", Ink.cyan)
                Legend("Ⅱ  ${m.hpbwHPlaneDeg.fmt(0)}°", Ink.amber)
                Legend("-3 dB", Ink.soft, dashed = true)
                Label(if (db) "dB" else "|E| / 峰值", Ink.soft, Type.small)
            }
            PolarPlot(live, reference, Modifier.fillMaxWidth().weight(1f))
            Label(if (reference != null) "虚线 A   /   实线 B（三维同步 A 残影）· 按峰值归一化"
                else if (p.isDipole || p.preset == ArrayPreset.YAGI_4EL || p.preset == ArrayPreset.UCA_8EL)
                    "垂直剖面  /  水平剖面      角度步长 1°"
                else "几何正交剖面   ·   青色 Ⅰ / 琥珀 Ⅱ   ·   标量场",
                Ink.soft, Type.small, Modifier.fillMaxWidth(), align = TextAlign.Center)
            Rule()
            val a = reference
            if (a != null) Comparison(a, live)
            else Summary(live)
        }
    }
}

@Composable
private fun Legend(label: String, color: Color, dashed: Boolean = false) {
    Row(horizontalArrangement = tight, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(20.dp, 10.dp)) {
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null)
        }
        Label(label, color, Type.label, mono = true)
    }
}

@Composable
private fun Summary(live: SimulationResult) {
    val m = live.metrics
    Row(Modifier.height(196.dp), gap, Alignment.CenterVertically) {
        Column(Modifier.weight(1f), gap) {
            val regular = live.params.hasGratingTest
            fun db(value: Float) = if (value <= -45f) "≤−45 dB" else "${value.fmt()} dB"
            Label(if (regular) "全空间次峰   /   采样估计" else "主束读数", Ink.soft, Type.label)
            if (regular) {
                Stat("上半球次峰", db(m.frontSecondaryDb))
                Stat("下半球最强", db(m.backPeakDb))
            }
            Stat("前后比", if (m.frontToBackDb >= 40f) "≥40 dB" else "${m.frontToBackDb.fmt()} dB")
        }
    }
}

@Composable
private fun Stat(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Label(name, Ink.soft, Type.body)
        Label(value, Ink.white, Type.section, mono = true)
    }
}

@Composable
private fun Comparison(reference: SimulationResult, live: SimulationResult) {
    val a = reference.metrics
    val b = live.metrics
    val p = live.params
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Label("REFERENCE A", Ink.soft, Type.small, mono = true)
        Label("LIVE B", Ink.cyan, Type.small, mono = true)
        val status = when {
            !p.hasGratingTest -> "不作栅瓣判定"
            b.gratingAtHorizon -> "副本与地平线相切"
            a.hasGratingLobe && !b.hasGratingLobe -> "栅瓣消除"
            b.hasGratingLobe && !a.hasGratingLobe -> "出现栅瓣"
            b.hasGratingLobe -> "均有栅瓣"
            else -> "均无栅瓣"
        }
        Label(status, if (b.hasGratingLobe) Ink.fault else Ink.soft, Type.label)
    }
    ParameterDiff(reference.params, p)
    Column(Modifier.background(Ink.canvas, wellShape).padding(12.dp, 6.dp), tight) {
        Row {
            Cell("测量", left = true)
            Cell("A")
            Cell("B")
            Cell("Δ B-A", Ink.cyan)
        }
        if (!p.isDipole) Diff("次峰 dB", a.peakSidelobeDb, b.peakSidelobeDb)
        Diff("Ⅰ 宽 °", a.hpbwEPlaneDeg, b.hpbwEPlaneDeg)
        Diff("Ⅱ 宽 °", a.hpbwHPlaneDeg, b.hpbwHPlaneDeg)
        Diff("D₀ dBi", a.directivityDbi, b.directivityDbi)
    }
}

@Composable
private fun ParameterDiff(a: SimulationParams, b: SimulationParams) {
    val changes = buildList {
        if (a.spacingLambda != b.spacingLambda) add("${a.spacingLambda.fmt(2)}λ → ${b.spacingLambda.fmt(2)}λ")
        if (a.windowFunction != b.windowFunction) add("${a.windowFunction.shortTitle} → ${b.windowFunction.shortTitle}")
        if (a.steerThetaDeg != b.steerThetaDeg) add("θ ${a.steerThetaDeg.fmt(0)}° → ${b.steerThetaDeg.fmt(0)}°")
        if (a.steerPhiDeg != b.steerPhiDeg) add("φ ${a.steerPhiDeg.fmt(0)}° → ${b.steerPhiDeg.fmt(0)}°")
    }
    Label(if (changes.isEmpty()) "A 与 B 激励、几何和扫描角相同" else changes.joinToString("   ·   "), Ink.soft, Type.label, lines = 2)
}

@Composable
private fun RowScope.Cell(value: String, color: Color = Ink.soft, left: Boolean = false) {
    Label(value, color, Type.body, Modifier.weight(1f), mono = true, align = if (left) TextAlign.Start else TextAlign.End)
}

@Composable
private fun Diff(label: String, a: Float, b: Float) {
    Row {
        Cell(label, left = true)
        Cell(a.fmt())
        Cell(b.fmt(), Ink.white)
        Cell((b - a).delta(), Ink.cyan)
    }
}

private val directions = Array(360) { degree ->
    val angle = Math.toRadians(degree.toDouble())
    Offset(sin(angle).toFloat(), -cos(angle).toFloat())
}

internal fun polarRadius(sample: PolarSample, mode: ScaleMode, range: Float): Float =
    if (mode == ScaleMode.LOG_DB) (1f + sample.relativeDb / range).coerceIn(0f, 1f)
    else sample.normalizedLinear.coerceIn(0f, 1f)

private fun axisPaint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Ink.soft.toArgb()
    textSize = size
    typeface = Typeface.MONOSPACE
    textAlign = Paint.Align.CENTER
}

private fun DrawScope.textAt(text: String, position: Offset, paint: Paint) {
    drawContext.canvas.nativeCanvas.drawText(text, position.x, position.y - (paint.ascent() + paint.descent()) / 2, paint)
}

private fun DrawScope.marker(point: Offset, color: Color, radius: Float) {
    drawCircle(Ink.canvas, radius + 1.5.dp.toPx(), point)
    drawCircle(color, radius, point)
}

private fun DrawScope.polarSize() = (size.minDimension / 2 - 39.dp.toPx()).coerceAtLeast(1f)

@Composable
private fun PolarPlot(live: SimulationResult, reference: SimulationResult?, modifier: Modifier) {
    val mode = live.params.scaleMode
    val range = live.params.dynamicRangeDb
    val grid = remember(mode, range) {
        Modifier.drawWithCache {
            val label = axisPaint(Type.tick.toPx())
            val db = mode == ScaleMode.LOG_DB
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            val half = if (db) 1f - 3f / range else 10f.pow(-3f / 20f)
            onDrawBehind {
                val r = polarSize()
                drawCircle(Ink.canvas, r)
                for (i in 0 until 360 step 5) {
                    val u = directions[i]
                    if (i % 30 == 0) drawLine(if (i % 90 == 0) Ink.grid else Ink.line, center, center + u * r, 1.dp.toPx())
                    drawLine(if (i % 15 == 0) Ink.soft else Ink.grid, center + u * r,
                        center + u * (r + (if (i % 15 == 0) 6 else 3).dp.toPx()), 1.dp.toPx())
                    if (i % 45 == 0) textAt("$i°", center + u * (r + 20.dp.toPx()), label)
                }
                val rings = if (db) when {
                    range >= 35f || range <= 25f -> 4
                    else -> 6
                } else 4
                for (i in 1..rings) {
                    val fraction = i.toFloat() / rings
                    drawCircle(if (i == rings) Ink.soft else Ink.grid, r * fraction, style = Stroke(1.dp.toPx()))
                    if (i != rings && (!db || rings <= 4 || i % 2 == 0)) {
                        val pos = center + directions[207] * (r * fraction)
                        textAt(if (db) ((fraction - 1) * range).fmt(0) else fraction.fmt(2), pos, label)
                    }
                }
                drawCircle(Ink.soft, r * half, style = Stroke(1.dp.toPx(), pathEffect = dash))
            }
        }
    }
    Box(modifier.background(Ink.canvas, wellShape).then(grid)) {
        if (reference != null) Cuts(reference, mode, range, true)
        Cuts(live, mode, range, false)
    }
}

@Composable
internal fun Cuts(result: SimulationResult, mode: ScaleMode, range: Float, reference: Boolean, miniature: Boolean = false) {
    val e = result.ePlaneCut
    val h = result.hPlaneCut
    val paths = remember { Path() to Path() }
    val density = LocalDensity.current
    val line = remember(reference, density) {
        with(density) {
            val dash = if (reference) PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 7.dp.toPx())) else null
            Stroke((if (reference) 2.6f else 3.6f).dp.toPx(), cap = StrokeCap.Round,
                join = StrokeJoin.Round, pathEffect = dash)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val r = if (miniature) size.minDimension * .46f else polarSize()
        fun trace(cut: List<PolarSample>, path: Path, color: Color) {
            path.rewind()
            var peak = 0
            for (i in cut.indices) {
                val p = center + directions[i] * (r * polarRadius(cut[i], mode, range))
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                if (cut[i].normalizedLinear > cut[peak].normalizedLinear) peak = i
            }
            path.close()
            if (!reference) drawPath(path, color.copy(alpha = .09f))
            drawPath(path, if (reference) color.copy(alpha = .8f) else color, style = line)
            if (!miniature && !reference && cut.any { it.relativeDb < cut[peak].relativeDb - 3 }) {
                marker(center + directions[peak] * (r * polarRadius(cut[peak], mode, range)), color, 3.6.dp.toPx())
            }
        }
        trace(h, paths.second, Ink.amber)
        trace(e, paths.first, Ink.cyan)
    }
}

@Composable
private fun SmithReadout(result: SimulationResult) {
    val points = result.smithCurve
    val center = points[points.size / 2]
    fun frequency(point: SmithPoint) = (result.params.frequencyGhz * (1 + point.freqOffsetRatio)).fmt(3)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Legend("起 ${frequency(points.first())}", Ink.soft)
        Legend("中心", Ink.white)
        Legend("止 ${frequency(points.last())} GHz", Ink.amber)
    }
    Rule()
    Stat("Γ  中心频率", "${center.gammaReal.fmt(3)} ${if (center.gammaImag >= 0) "+" else "-"} j${abs(center.gammaImag).fmt(3)}")
    Stat("S11", "${center.s11Db.fmt()} dB")
    Stat("VSWR", center.vswr.fmt(2))
    Label("虚线 VSWR = 2   ·   55 Ω 串联谐振   Q = 5.2", Ink.soft, Type.small)
}

@Composable
private fun SmithPlot(points: List<SmithPoint>, modifier: Modifier, compact: Boolean = false) {
    val grid = remember(compact) {
        Modifier.drawWithCache {
            val r = (size.minDimension / 2 - (if (compact) 5 else 24).dp.toPx()).coerceAtLeast(1f)
            val c = Offset(size.width / 2, size.height / 2)
            val disk = Path().apply { addOval(Rect(c, r)) }
            val values = if (compact) floatArrayOf(.5f, 1f, 2f) else floatArrayOf(.2f, .5f, 1f, 2f, 5f)
            val axis = axisPaint(Type.tick.toPx())
            val fine = Stroke(1.dp.toPx())
            val dashed = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            onDrawBehind {
                drawCircle(Ink.canvas, r)
                clipPath(disk) {
                    for (v in values) {
                        drawCircle(Ink.grid, r / (1 + v), c + Offset(r * v / (1 + v), 0f), style = fine)
                        drawCircle(Ink.grid, r / v, c + Offset(r, -r / v), style = fine)
                        drawCircle(Ink.grid, r / v, c + Offset(r, r / v), style = fine)
                    }
                }
                drawCircle(Ink.soft, r, style = fine)
                drawLine(Ink.soft, c - Offset(r, 0f), c + Offset(r, 0f), 1.dp.toPx())
                drawLine(Ink.white, c - Offset(0f, 6.dp.toPx()), c + Offset(0f, 6.dp.toPx()), 1.6.dp.toPx())
                drawCircle(Ink.soft, r / 3f, style = dashed)
                if (!compact) for (v in values) {
                    textAt(v.fmt(), c + Offset((v - 1) / (v + 1) * r, 12.dp.toPx()), axis)
                    val z = Offset(v * v - 1, -2 * v) / (1 + v * v) * (r + 15.dp.toPx())
                    textAt("+${v.fmt()}", c + z, axis)
                    textAt("-${v.fmt()}", c + Offset(z.x, -z.y), axis)
                }
            }
        }
    }
    val path = remember { Path() }
    Canvas(modifier.background(Ink.canvas, wellShape).then(grid)) {
        val r = (size.minDimension / 2 - (if (compact) 5 else 24).dp.toPx()).coerceAtLeast(1f)
        fun at(p: SmithPoint) = center + Offset(p.gammaReal, -p.gammaImag) * r
        path.rewind()
        points.forEachIndexed { i, p ->
            val xy = at(p)
            if (i == 0) path.moveTo(xy.x, xy.y) else path.lineTo(xy.x, xy.y)
        }
        drawPath(path, Ink.cyan, style = Stroke((if (compact) 2 else 3).dp.toPx(), join = StrokeJoin.Round))
        val dot = (if (compact) 2 else 4).dp.toPx()
        marker(at(points.first()), Ink.soft, dot)
        marker(at(points.last()), Ink.amber, dot)
        marker(at(points[points.size / 2]), Ink.white, dot * 1.25f)
    }
}
