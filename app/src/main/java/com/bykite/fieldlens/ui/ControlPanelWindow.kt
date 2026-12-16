package com.bykite.fieldlens.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.*
import com.bykite.fieldlens.rfengine.*
import kotlin.math.*

@Composable
fun ControlPanelWindow(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    if (state.result.lesson != null) return LessonControls(state, modifier)
    val p = state.params
    val m = state.result.metrics
    val custom = p.customElements != null
    val steerable = custom || p.preset.supportsSteering
    var settings by remember { mutableStateOf(false) }
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
            Column(Modifier.weight(1f)) {
                Label("FieldLens", Ink.white, Type.section, strong = true)
                Label("${p.frequencyGhz.fmt(if (p.frequencyGhz < 1) 3 else 2)} GHz · ${m.elementCount} 阵元", Ink.soft, Type.small)
            }
            Key("空间实验", primary = true) { FieldLensStore.switchLab() }
            WindowKey(Instrument.FIELD)
            WindowKey(Instrument.ANALYZER)
            WindowKey(Instrument.LAB)
        }
        Row(Modifier.fillMaxWidth().background(Ink.canvas, wellShape).padding(16.dp, 14.dp)) {
            Reading("D₀  dBi", m.directivityDbi.fmt())
            Reading("Ⅰ 宽  °", m.hpbwEPlaneDeg.fmt(0))
            Reading("次峰 dB", if (p.isDipole) "—" else m.peakSidelobeDb.fmt())
            Reading("Ⅱ 宽  °", m.hpbwHPlaneDeg.fmt(0))
        }
        Experiment(state)
        Rule()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = tight) {
            Label(p.customName ?: p.preset.shortTitle, Ink.white, Type.section, Modifier.weight(1f), strong = true)
            Key(if (state.demoTourStep != null) "停止演示" else "自动演示",
                active = state.demoTourStep != null) { FieldLensStore.toggleDemoTour() }
            if (steerable) Key(if (state.autoSweepEnabled) "停止扫描" else "自动扫描",
                active = state.autoSweepEnabled) { FieldLensStore.toggleAutoSweep() }
            Key(if (settings) "返回调参" else "显示设置", active = settings) { settings = !settings }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            when {
                settings -> DisplaySettings(state)
                !steerable -> FixedPattern(state)
                else -> {
                    ScaleControl("θ₀  俯仰", p.steerThetaDeg, -60f..60f, 1f, reference = 0f) { v ->
                        FieldLensStore.updateParams { it.copy(steerThetaDeg = v) }
                    }
                    ScaleControl("φ₀  方位", p.steerPhiDeg, -180f..180f, 1f, reference = 0f) { v ->
                        FieldLensStore.updateParams { it.copy(steerPhiDeg = v) }
                    }
                    if (custom) {
                        Label("坐标与激励由 JSON 指定。自定义点集不作规则阵栅瓣判定。", Ink.soft, Type.body, lines = 2)
                        Topology(state.result.elements, Modifier.fillMaxWidth().height(100.dp))
                    } else {
                        val arc = p.preset == ArrayPreset.UCA_8EL
                        ScaleControl(if (arc) "圆周弧长" else "阵元间距", p.spacingLambda, .25f..1.45f, .01f,
                            reference = if (arc) null else m.gratingLobeMarginLambda, alert = m.hasGratingLobe) { v ->
                            FieldLensStore.updateParams { it.copy(spacingLambda = v) }
                        }
                        Row(horizontalArrangement = tight, verticalAlignment = Alignment.CenterVertically) {
                            Label("幅度窗", Ink.soft, Type.label, Modifier.width(82.dp))
                            WindowFunction.entries.forEach { w ->
                                Key(w.shortTitle, Modifier.weight(if (w == WindowFunction.CHEBYSHEV) 1.35f else 1f),
                                    active = w == p.windowFunction) {
                                    FieldLensStore.updateParams { it.copy(windowFunction = w) }
                                }
                            }
                        }
                    }
                }
            }
        }
        Rule()
        Presets(if (custom) null else p.preset)
    }
}

internal val SimulationParams.isDipole get() = customElements == null && preset == ArrayPreset.HALF_WAVE_DIPOLE
internal val SimulationParams.hasGratingTest get() = customElements == null && preset.supportsSteering && preset != ArrayPreset.UCA_8EL

@Composable
private fun RowScope.Reading(name: String, value: String) {
    Column(Modifier.weight(1f)) {
        Label(name, Ink.soft, Type.small)
        Label(value, Ink.white, Type.reading, mono = true, strong = true)
    }
}

@Composable
private fun Experiment(state: FieldLensUiState) {
    val a = state.reference
    val p = state.params
    val fix = state.diagnostics.firstOrNull { it.id == "grating_lobe" }
    val canTaper = p.customElements == null && p.preset.supportsSteering
    val tapered = p.windowFunction == WindowFunction.CHEBYSHEV
    Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically) {
        if (a == null) {
            Key("锁定参考 A", Modifier.weight(1f), primary = fix == null) { FieldLensStore.toggleReference() }
        } else {
            Key("恢复 A", Modifier.weight(1f)) { FieldLensStore.restoreReference() }
            Key("清除 A") { FieldLensStore.toggleReference() }
        }
        if (p.hasGratingTest) {
            if (fix != null) Key("消除栅瓣", Modifier.weight(1.25f), primary = true) { FieldLensStore.applyDiagnosticFix(fix) }
            else Key("观察栅瓣", Modifier.weight(1.25f), primary = a != null && state.comparison == null) {
                FieldLensStore.updateParams { it.copy(spacingLambda = 1.20f) }
            }
        }
        if (canTaper && fix == null) {
            Key(if (tapered) "均匀加权" else "抑制旁瓣", Modifier.weight(1.25f),
                primary = a != null && !tapered && (!p.hasGratingTest || state.comparison != null)) {
                FieldLensStore.updateParams { it.copy(windowFunction = if (tapered) WindowFunction.UNIFORM else WindowFunction.CHEBYSHEV) }
            }
        }
    }
    val message = when {
        state.demoTourCaption != null -> state.demoTourCaption
        state.result.metrics.gratingAtHorizon -> "副本中心恰在地平线，贴片模型在此方向为零。"
        fix != null -> "出现栅瓣 · 间距过大，多个方向同时同相叠加。"
        state.autoSweepEnabled -> "自动扫描中 · 手动调参即停扫"
        a != null && tapered && a.params.windowFunction != p.windowFunction ->
            "相对 A   次峰 ${(state.result.metrics.peakSidelobeDb - a.metrics.peakSidelobeDb).delta()} dB   Ⅰ 宽 ${(state.result.metrics.hpbwEPlaneDeg - a.metrics.hpbwEPlaneDeg).delta()}°"
        state.comparison != null -> state.comparison
        a != null -> "参考 A 已锁定 · 三维叠加 A 残影，分析仪虚线保留 A"
        p.hasGratingTest -> "锁定参考 A，或点「自动演示」看离面栅瓣与 3D 残影对照。"
        else -> "锁定参考后，可在三维残影与分析仪比较两次实验。"
    }
    val messageColor = when {
        fix != null -> Ink.fault
        state.demoTourCaption != null -> Ink.cyan
        else -> Ink.soft
    }
    Label(message, messageColor, Type.label, Modifier.fillMaxWidth(), lines = 2)
}

@Composable
private fun DisplaySettings(state: FieldLensUiState) {
    Column(verticalArrangement = gap) {
        Row(horizontalArrangement = tight) {
            RenderStyle.entries.forEach { style ->
                Key(style.titleZh, Modifier.weight(1f), active = state.params.renderStyle == style) { FieldLensStore.setRenderStyle(style) }
            }
        }
        Row(horizontalArrangement = tight, verticalAlignment = Alignment.CenterVertically) {
            ScaleMode.entries.forEach { mode ->
                Key(mode.titleZh, Modifier.weight(1f), active = state.params.scaleMode == mode) { FieldLensStore.setScaleMode(mode) }
            }
            if (state.params.scaleMode == ScaleMode.LOG_DB) {
                listOf(20f, 30f, 40f).forEach { db ->
                    Key("${db.fmt(0)}dB", active = abs(state.params.dynamicRangeDb - db) < 0.5f) {
                        FieldLensStore.setDynamicRangeDb(db)
                    }
                }
            }
        }
        Row(horizontalArrangement = tight) {
            Key("正交剖面", Modifier.weight(1f), active = state.showCutPlanes) { FieldLensStore.toggleCutPlanes() }
            Key("参考残影", Modifier.weight(1f), active = state.showReferenceGhost) { FieldLensStore.toggleReferenceGhost() }
            Key("相位色", Modifier.weight(1f), active = state.showPhaseColors) { FieldLensStore.togglePhaseColors() }
        }
        Row(horizontalArrangement = tight) {
            Key("坐标环", Modifier.weight(1f), active = state.showCutRings) { FieldLensStore.toggleCutRings() }
            Key("悬浮读数", Modifier.weight(1f), active = state.showFloatingBadge) { FieldLensStore.toggleFloatingBadge() }
        }
        Label("青色 Ⅰ、琥珀 Ⅱ 为正交剖面。白色轮廓标出 A。阵元高度表示幅度，颜色表示相位。", Ink.soft, Type.small, lines = 2)
        Label("仿真更新 #${state.simulationCount}    运行 ${state.uptimeSeconds} s", Ink.muted, Type.small, mono = true)
        state.statusMessage?.let { Label(it, Ink.soft, Type.small, lines = 1) }
    }
}

@Composable
private fun FixedPattern(state: FieldLensUiState) {
    val dipole = state.params.isDipole
    Row(Modifier.fillMaxWidth().background(Ink.canvas, wellShape).padding(12.dp),
        horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
        Topology(state.result.elements, Modifier.size(100.dp), state.params.preset)
        Column(verticalArrangement = tight) {
            Label(if (dipole) "水平全向" else "端射阵列", Ink.cyan, Type.section)
            Label(if (dipole) "沿振子轴向观察零点。水平面上各方向等强，没有唯一主瓣。"
                else "反射器、有源振子与两个引向器沿 X 轴排列。比较主瓣及反向辐射。", Ink.soft, Type.body, lines = 3)
            if (!dipole) Label("F/B   ${state.result.metrics.frontToBackDb.fmt()} dB", Ink.white, Type.body, mono = true)
        }
    }
    Label("固定天线 · 只改变观察方向", Ink.soft, Type.label)
    Row(horizontalArrangement = gap) {
        VolumeCameraPreset.entries.forEach { view ->
            Key(view.titleZh, Modifier.weight(1f), active = view == state.cameraPreset) { FieldLensStore.setCameraPreset(view) }
        }
    }
    Row(horizontalArrangement = gap) {
        ScaleMode.entries.forEach { mode ->
            Key(mode.titleZh, Modifier.weight(1f), active = mode == state.params.scaleMode) {
                FieldLensStore.setScaleMode(mode)
            }
        }
    }
    Label(if (dipole) "切到线性场强，观察振子轴上相消形成的零点。" else "切到线性场强，观察背瓣相对主瓣的大小。", Ink.soft, Type.label, lines = 2)
}

@Composable
internal fun ScaleControl(
    name: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float,
    reference: Float?, alert: Boolean = false, hint: String? = null, set: (Float) -> Unit,
) {
    val spacing = step < 1f
    val color = if (alert) Ink.fault else Ink.cyan
    val display = if (spacing) "${value.fmt(2)} λ" else "${value.fmt(0)}°"
    val span = range.endInclusive - range.start
    val update by rememberUpdatedState(set)
    fun snap(v: Float) = update(((v / step).roundToInt() * step).coerceIn(range))
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(name, Ink.soft, Type.body, Modifier.width(144.dp))
            Label(hint ?: if (spacing && reference != null) "保守参考 ${reference.fmt(2)}λ"
                else if (spacing) "不判定规则栅瓣" else "${range.start.fmt(0)}°  /  ${range.endInclusive.fmt(0)}°",
                Ink.muted, Type.small, Modifier.weight(1f))
            Label(display, if (alert) Ink.fault else Ink.white, Type.section, mono = true, strong = true)
        }
        Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            StepKey(false, name) { snap(value - step) }
            Canvas(Modifier.weight(1f).height(52.dp).semantics {
                contentDescription = name
                stateDescription = display
                progressBarRangeInfo = ProgressBarRangeInfo(value, range, (span / step).roundToInt() - 1)
                setProgress { snap(it); true }
            }.pointerInput(range) {
                detectTapGestures { snap(range.start + it.x / size.width * span) }
            }.pointerInput(range) {
                detectHorizontalDragGestures { change, _ -> snap(range.start + change.position.x / size.width * span) }
            }) {
                val y = center.y
                val x = size.width * ((value - range.start) / span).coerceIn(0f, 1f)
                drawLine(Ink.grid, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                val anchor = if (spacing) 0f else center.x
                drawLine(color, Offset(anchor, y), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
                for (i in 0..24) {
                    val px = i * size.width / 24
                    drawLine(if (i % 6 == 0) Ink.soft else Ink.grid, Offset(px, y + 5.dp.toPx()),
                        Offset(px, y + (if (i % 6 == 0) 12 else 8).dp.toPx()), 1.dp.toPx())
                }
                if (reference != null) {
                    val px = (reference - range.start) / span * size.width
                    drawLine(if (spacing) Ink.amber else Ink.soft, Offset(px, y - 10.dp.toPx()), Offset(px, y + 4.dp.toPx()), 2.dp.toPx())
                }
                drawCircle(Ink.canvas, 10.dp.toPx(), Offset(x, y))
                drawCircle(Ink.white, 8.dp.toPx(), Offset(x, y))
                drawCircle(color, 4.dp.toPx(), Offset(x, y))
            }
            StepKey(true, name) { snap(value + step) }
        }
    }
}

@Composable
private fun Presets(selected: ArrayPreset?) {
    val rows = remember { ArrayPreset.entries.chunked(3) }
    for (row in rows) {
        Row(horizontalArrangement = gap) {
            for (preset in row) {
                val elements = remember(preset) {
                    RfPhysicsEngine.buildElements(SimulationParams(preset, spacingLambda = preset.defaultSpacingLambda))
                }
                Key(preset.shortTitle,
                    Modifier.weight(1f).height(72.dp), active = preset == selected,
                    graphic = { Topology(elements, Modifier.size(42.dp), preset, if (preset == selected) Ink.cyan else Ink.soft) }
                ) { FieldLensStore.selectPreset(preset) }
            }
        }
    }
}

@Composable
internal fun Topology(
    elements: List<AntennaElement>, modifier: Modifier, preset: ArrayPreset? = null, color: Color = Ink.cyan,
) {
    Canvas(modifier) {
        val radius = size.minDimension * .42f
        val x0 = (elements.maxOf { it.xLambda } + elements.minOf { it.xLambda }) / 2
        val z0 = (elements.maxOf { it.zLambda } + elements.minOf { it.zLambda }) / 2
        val extent = elements.maxOf { max(abs(it.xLambda - x0), abs(it.zLambda - z0)) }
        val scale = radius / extent.coerceAtLeast(.001f)
        val diameter = min(12.dp.toPx(), radius * when { elements.size > 64 -> .085f; elements.size > 24 -> .15f; else -> .31f })
        val peak = elements.maxOf { it.amplitude }.coerceAtLeast(1e-12f)
        elements.forEach { e ->
            val p = center + Offset(e.xLambda - x0, e.zLambda - z0) * scale
            val ink = color.copy(alpha = .22f + .78f * e.amplitude / peak)
            when (preset) {
                ArrayPreset.HALF_WAVE_DIPOLE -> {
                    for (sign in listOf(-1, 1)) drawLine(ink, center + Offset(0f, sign * radius * .16f),
                        center + Offset(0f, sign * radius), diameter, StrokeCap.Round)
                }
                ArrayPreset.YAGI_4EL -> drawLine(ink, p - Offset(0f, radius * .7f), p + Offset(0f, radius * .7f),
                    diameter * .65f, StrokeCap.Round)
                else -> drawCircle(ink, diameter / 2, p)
            }
        }
    }
}
