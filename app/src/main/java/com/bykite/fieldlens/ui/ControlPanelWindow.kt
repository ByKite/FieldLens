package com.bykite.fieldlens.ui

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.WINDOW_RF_ADVISOR_ID
import com.bykite.fieldlens.WINDOW_RF_ANALYZER_ID
import com.bykite.fieldlens.WINDOW_RF_VOLUME_ID
import com.bykite.fieldlens.rfengine.ArrayPreset
import com.bykite.fieldlens.rfengine.DiagnosticSeverity
import com.bykite.fieldlens.rfengine.RenderStyle
import com.bykite.fieldlens.rfengine.ScaleMode
import com.bykite.fieldlens.rfengine.WindowFunction
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay

@Composable
fun ControlPanelWindow(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    val navigator = LocalSpatialNavigator.current

    var volumeOpen by remember { mutableStateOf(false) }
    var analyzerOpen by remember { mutableStateOf(false) }
    var advisorOpen by remember { mutableStateOf(false) }

    // Auto-launch the 3D Volumetric Lobe + Polar/Smith Analyzer windows so spatial multi-window is immediate
    LaunchedEffect(Unit) {
        delay(350L)
        try {
            navigator.openWindowContainer(WINDOW_RF_VOLUME_ID, "primary_volume")
            volumeOpen = true
            delay(250L)
            navigator.openWindowContainer(WINDOW_RF_ANALYZER_ID, "primary_analyzer")
            analyzerOpen = true
            Log.e("FieldLens", "Auto-opened 3D Volumetric Stage + Polar/Smith Analyzer")
        } catch (t: Throwable) {
            Log.e("FieldLens", "Auto-open spatial containers warning: ${t.message}")
        }
    }

    val params = state.params
    val metrics = state.result.metrics
    val topAlert = state.diagnostics.firstOrNull { it.severity != DiagnosticSeverity.OK }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FieldColors.CanvasBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Compact Header + Key Telemetry + Multi-Window Dock
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "FieldLens",
                        color = FieldColors.TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(FieldColors.CyanPrimary.copy(alpha = 0.18f))
                            .border(1.dp, FieldColors.CyanPrimary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "空间电磁场与相控阵实验室",
                            color = FieldColors.CyanPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Text(
                    text = params.customName ?: "${params.preset.titleZh} · ${"%.2f".format(params.frequencyGhz)} GHz · ${metrics.elementCount} 振子",
                    color = FieldColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }

            // Spatial Multi-Window Launcher Bar
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WindowToggleButton(
                    label = "3D 体积场",
                    active = volumeOpen,
                    accent = FieldColors.CyanPrimary,
                    onClick = {
                        if (volumeOpen) {
                            navigator.closeWindowContainer(WINDOW_RF_VOLUME_ID, "primary_volume")
                            volumeOpen = false
                        } else {
                            navigator.openWindowContainer(WINDOW_RF_VOLUME_ID, "primary_volume")
                            volumeOpen = true
                        }
                    },
                )
                WindowToggleButton(
                    label = "极坐标 / Smith",
                    active = analyzerOpen,
                    accent = FieldColors.AmberAccent,
                    onClick = {
                        if (analyzerOpen) {
                            navigator.closeWindowContainer(WINDOW_RF_ANALYZER_ID, "primary_analyzer")
                            analyzerOpen = false
                        } else {
                            navigator.openWindowContainer(WINDOW_RF_ANALYZER_ID, "primary_analyzer")
                            analyzerOpen = true
                        }
                    },
                )
                WindowToggleButton(
                    label = "AI 射频助教",
                    active = advisorOpen,
                    accent = FieldColors.EmeraldOk,
                    onClick = {
                        if (advisorOpen) {
                            navigator.closeWindowContainer(WINDOW_RF_ADVISOR_ID, "primary_advisor")
                            advisorOpen = false
                        } else {
                            navigator.openWindowContainer(WINDOW_RF_ADVISOR_ID, "primary_advisor")
                            advisorOpen = true
                        }
                    },
                )
            }
        }

        // 2. Single-row High-Contrast Telemetry Strip (4 core RF metrics)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "主瓣方向性 D₀",
                value = "${"%.1f".format(metrics.directivityDbi)} dBi",
                accent = FieldColors.CyanPrimary,
            )
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "半功率波束宽 HPBW",
                value = "${"%.1f".format(metrics.hpbwEPlaneDeg)}° / ${"%.1f".format(metrics.hpbwHPlaneDeg)}°",
                accent = FieldColors.AmberAccent,
            )
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "最高旁瓣电平 SLL",
                value = "${"%.1f".format(metrics.peakSidelobeDb)} dB",
                accent = if (metrics.peakSidelobeDb <= -20f) FieldColors.EmeraldOk else FieldColors.TextPrimary,
            )
            MetricPill(
                modifier = Modifier.weight(1f),
                label = "空间状态 / VSWR",
                value = if (metrics.hasGratingLobe) "⚠ 栅瓣溢出" else "VSWR ${"%.2f".format(metrics.activeVswr)}",
                accent = if (metrics.hasGratingLobe || metrics.activeVswr > 2.2f) FieldColors.CoralAlert else FieldColors.EmeraldOk,
            )
        }

        // 3. Main Two-Column Workbench (Left: Presets, Right: Live RF Parameter Deck)
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Left Column: 6 Antenna Presets + Custom JSON shortcut
            Column(
                modifier = Modifier
                    .width(248.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FieldColors.CardSurface)
                    .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(14.dp))
                    .padding(10.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "天线阵列拓扑预设",
                    color = FieldColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                ArrayPreset.entries.forEach { preset ->
                    val selected = params.customElements == null && params.preset == preset
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) FieldColors.CardSurfaceActive else FieldColors.CardSubtle)
                            .border(
                                1.dp,
                                if (selected) FieldColors.BorderActive else FieldColors.BorderHairline,
                                RoundedCornerShape(10.dp),
                            )
                            .semantics { contentDescription = preset.shortTitle }
                            .clickable { FieldLensStore.selectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = preset.titleZh,
                                color = if (selected) FieldColors.CyanPrimary else FieldColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${"%.2f".format(preset.defaultFreqGhz)}G",
                                color = FieldColors.TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Text(
                            text = preset.descriptionZh,
                            color = FieldColors.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Right Column: Real-Time Steering, Spacing, Tapering & Render Controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FieldColors.CardSurface)
                    .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(14.dp))
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "相控阵实时物理调参",
                        color = FieldColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ActionChip(
                        label = if (state.autoSweepEnabled) "● 自动波束扫描中" else "▶ 开启自动波束扫描",
                        active = state.autoSweepEnabled,
                        accent = FieldColors.CyanPrimary,
                        onClick = { FieldLensStore.toggleAutoSweep() },
                    )
                }

                // Slider 1: Steer Elevation Theta_0
                ParameterSliderRow(
                    title = "电子扫描俯仰角 θ₀",
                    valueText = "${"%.0f".format(params.steerThetaDeg)}°",
                    value = params.steerThetaDeg,
                    valueRange = -60f..60f,
                    enabled = params.preset.supportsSteering || params.customElements != null,
                    onValueChange = { v ->
                        FieldLensStore.stopAutoSweep()
                        FieldLensStore.updateParams { it.copy(steerThetaDeg = v) }
                    },
                )

                // Slider 2: Steer Azimuth Phi_0
                ParameterSliderRow(
                    title = "电子扫描方位角 φ₀",
                    valueText = "${"%.0f".format(params.steerPhiDeg)}°",
                    value = params.steerPhiDeg,
                    valueRange = -180f..180f,
                    enabled = params.preset.supportsSteering || params.customElements != null,
                    onValueChange = { v ->
                        FieldLensStore.stopAutoSweep()
                        FieldLensStore.updateParams { it.copy(steerPhiDeg = v) }
                    },
                )

                // Slider 3: Element Spacing d/lambda (with Grating Lobe warning hint)
                val safeLimit = metrics.gratingLobeMarginLambda
                ParameterSliderRow(
                    title = "阵元电间距 d / λ（安全上限 ${"%.2f".format(safeLimit)}λ）",
                    valueText = "${"%.2f".format(params.spacingLambda)} λ",
                    value = params.spacingLambda,
                    valueRange = 0.25f..1.45f,
                    enabled = params.preset != ArrayPreset.HALF_WAVE_DIPOLE && params.preset != ArrayPreset.YAGI_4EL && params.customElements == null,
                    highlightAlert = metrics.hasGratingLobe,
                    onValueChange = { v ->
                        FieldLensStore.updateParams { it.copy(spacingLambda = v) }
                    },
                )

                // Amplitude Tapering Window Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "阵元幅度加权窗函数（抑制旁瓣）",
                        color = FieldColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WindowFunction.entries.forEach { wf ->
                            ActionChip(
                                label = wf.shortTitle,
                                active = params.windowFunction == wf,
                                accent = FieldColors.CyanPrimary,
                                onClick = {
                                    FieldLensStore.updateParams { it.copy(windowFunction = wf) }
                                },
                            )
                        }
                    }
                }

                // Scale Mode & 3D Render Style Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(0.9f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text("增益坐标刻度", color = FieldColors.TextSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ScaleMode.entries.forEach { sm ->
                                ActionChip(
                                    label = sm.titleZh,
                                    active = params.scaleMode == sm,
                                    accent = FieldColors.AmberAccent,
                                    onClick = { FieldLensStore.setScaleMode(sm) },
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1.45f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text("3D 辐射体渲染材质", color = FieldColors.TextSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RenderStyle.entries.forEach { rs ->
                                ActionChip(
                                    label = rs.titleZh,
                                    active = params.renderStyle == rs,
                                    accent = FieldColors.MagentaPeak,
                                    onClick = { FieldLensStore.setRenderStyle(rs) },
                                )
                            }
                        }
                    }
                }

                // Inline Quick RF Diagnostic Alert Strip with 1-click Fix
                if (topAlert != null) {
                    val alertColor = if (topAlert.severity == DiagnosticSeverity.CRITICAL) {
                        FieldColors.CoralAlert
                    } else {
                        FieldColors.AmberAccent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(alertColor.copy(alpha = 0.14f))
                            .border(1.dp, alertColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI 诊断 · ${topAlert.titleZh}",
                                color = alertColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = topAlert.explanationZh,
                                color = FieldColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (topAlert.actionLabelZh != null && topAlert.fixParams != null) {
                            ActionChip(
                                label = topAlert.actionLabelZh,
                                active = true,
                                accent = alertColor,
                                onClick = { FieldLensStore.applyDiagnosticFix(topAlert) },
                            )
                        }
                    }
                }
            }
        }

        // 4. Minimal Footer Bar (Status + Runtime stability counter)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.statusMessage ?: "提示：直接拖拽 3D 体积窗可 360° 绕看辐射主瓣，或点击右上角展开全套 4 窗空间实验台",
                color = FieldColors.TextSecondary,
                fontSize = 12.sp,
            )
            Text(
                text = "仿真帧 #${state.simulationCount} · 运行 ${state.uptimeSeconds}s",
                color = FieldColors.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun WindowToggleButton(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else FieldColors.ChipIdleBg)
            .border(1.dp, if (active) accent else FieldColors.BorderHairline, RoundedCornerShape(12.dp))
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            text = if (active) "● $label" else "+ $label",
            color = if (active) FieldColors.TextPrimary else FieldColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MetricPill(
    modifier: Modifier,
    label: String,
    value: String,
    accent: Color,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(FieldColors.CardSurface)
            .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = label, color = FieldColors.TextSecondary, fontSize = 11.sp)
        Text(text = value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ParameterSliderRow(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    highlightAlert: Boolean = false,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = if (enabled) FieldColors.TextPrimary else FieldColors.TextMuted,
                fontSize = 13.sp,
            )
            Text(
                text = valueText,
                color = when {
                    !enabled -> FieldColors.TextMuted
                    highlightAlert -> FieldColors.CoralAlert
                    else -> FieldColors.CyanPrimary
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(26.dp),
        )
    }
}

@Composable
fun ActionChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else FieldColors.ChipIdleBg)
            .border(1.dp, if (active) accent else FieldColors.BorderHairline, RoundedCornerShape(10.dp))
            .semantics { contentDescription = label }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (active) FieldColors.TextPrimary else FieldColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
