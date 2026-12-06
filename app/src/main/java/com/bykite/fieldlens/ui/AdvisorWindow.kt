package com.bykite.fieldlens.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.rfengine.DiagnosticSeverity
import com.bykite.fieldlens.rfengine.RfAdvisorEngine
import com.pico.spatial.ui.design.Text

@Composable
fun AdvisorWindow(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) } // 0=Diagnostics, 1=Challenges, 2=JSON Ext

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FieldColors.CanvasBg)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "AI 射频工程助教 & 实验工坊",
                color = FieldColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "离线确定性电磁推理引擎 · 一键参数调优 · 开源 JSON 阵列扩展",
                color = FieldColors.TextSecondary,
                fontSize = 12.sp,
            )
        }

        // Tab Bar
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(
                label = "智能物理诊断 (${state.diagnostics.size})",
                active = activeTab == 0,
                accent = FieldColors.CyanPrimary,
                onClick = { activeTab = 0 },
            )
            ActionChip(
                label = "引导实验挑战 (3)",
                active = activeTab == 1,
                accent = FieldColors.AmberAccent,
                onClick = { activeTab = 1 },
            )
            ActionChip(
                label = "JSON 二次开发",
                active = activeTab == 2,
                accent = FieldColors.EmeraldOk,
                onClick = { activeTab = 2 },
            )
        }

        // Tab Body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (activeTab) {
                0 -> DiagnosticsTabContent(state)
                1 -> ChallengesTabContent(state)
                2 -> JsonExtensionTabContent()
            }
        }
    }
}

@Composable
private fun DiagnosticsTabContent(state: com.bykite.fieldlens.FieldLensUiState) {
    state.diagnostics.forEach { diag ->
        val accent = when (diag.severity) {
            DiagnosticSeverity.CRITICAL -> FieldColors.CoralAlert
            DiagnosticSeverity.WARNING -> FieldColors.AmberAccent
            DiagnosticSeverity.OK -> FieldColors.EmeraldOk
        }
        val badgeText = when (diag.severity) {
            DiagnosticSeverity.CRITICAL -> "严重告警"
            DiagnosticSeverity.WARNING -> "工程提示"
            DiagnosticSeverity.OK -> "状态健康"
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(FieldColors.CardSurface)
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = diag.titleZh,
                    color = accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(text = badgeText, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Text(
                text = diag.explanationZh,
                color = FieldColors.TextPrimary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            if (diag.actionLabelZh != null && diag.fixParams != null) {
                ActionChip(
                    label = "⚡ ${diag.actionLabelZh}",
                    active = true,
                    accent = accent,
                    onClick = { FieldLensStore.applyDiagnosticFix(diag) },
                )
            }
        }
    }
}

@Composable
private fun ChallengesTabContent(state: com.bykite.fieldlens.FieldLensUiState) {
    val activeIdx = state.activeChallengeIndex
    val eval = state.challengeEvaluation

    FieldLensStore.challenges.forEachIndexed { idx, ch ->
        val isSelected = activeIdx == idx
        val passed = isSelected && eval?.passed == true
        val borderCol = when {
            passed -> FieldColors.EmeraldOk
            isSelected -> FieldColors.AmberAccent
            else -> FieldColors.BorderHairline
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isSelected) FieldColors.CardSurfaceActive else FieldColors.CardSurface)
                .border(1.dp, borderCol, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = ch.titleZh,
                    color = if (passed) FieldColors.EmeraldOk else FieldColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                ActionChip(
                    label = if (isSelected) (if (passed) "✓ 已通关" else "进行中 ${eval?.score ?: 0}分") else "开始挑战",
                    active = isSelected,
                    accent = if (passed) FieldColors.EmeraldOk else FieldColors.AmberAccent,
                    onClick = { FieldLensStore.startChallenge(idx) },
                )
            }
            Text(text = ch.scenarioZh, color = FieldColors.TextSecondary, fontSize = 12.sp)
            Text(text = "目标：${ch.goalSummaryZh}", color = FieldColors.CyanPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)

            if (isSelected && eval != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(FieldColors.CardSubtle)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    eval.checklist.forEach { (item, ok) ->
                        Text(
                            text = if (ok) "✓ $item" else "○ $item",
                            color = if (ok) FieldColors.EmeraldOk else FieldColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = eval.feedbackZh,
                        color = if (eval.passed) FieldColors.EmeraldOk else FieldColors.AmberAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun JsonExtensionTabContent() {
    val state by FieldLensStore.uiState.collectAsState()
    val clipboard = LocalClipboardManager.current
    val currentJson = remember(state.simulationCount) {
        FieldLensStore.exportCurrentJson()
    }
    var jsonFeedback by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FieldColors.CardSurface)
            .border(1.dp, FieldColors.BorderHairline, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "开放阵列插件协议 (FieldLens Array Spec v1)",
            color = FieldColors.EmeraldOk,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "支持高校师生与开发者通过任意三维阵元坐标 (x, y, z) 与复激励权重 (amp, phaseDeg) 导入/导出自定义阵列 JSON，实时在 PICO OS 6 空间体积窗渲染。",
            color = FieldColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(
                label = "⚡ 导入示例 6 元环阵",
                active = true,
                accent = FieldColors.EmeraldOk,
                onClick = {
                    val ok = FieldLensStore.importSampleCustomArray()
                    jsonFeedback = if (ok) "已导入内置 6 元六边形环阵" else "导入失败"
                },
            )
            ActionChip(
                label = "从剪贴板导入 JSON",
                active = false,
                accent = FieldColors.AmberAccent,
                onClick = {
                    val text = clipboard.getText()?.text.orEmpty().trim()
                    if (text.isEmpty()) {
                        jsonFeedback = "剪贴板为空，请先复制 FieldLens Array Spec v1 JSON"
                        FieldLensStore.notifyStatus(jsonFeedback!!)
                    } else {
                        val ok = FieldLensStore.importCustomJson(text)
                        jsonFeedback = if (ok) "已成功从剪贴板导入自定义阵列" else "剪贴板 JSON 格式校验未通过"
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(
                label = "复制完整 JSON 到剪贴板",
                active = false,
                accent = FieldColors.CyanPrimary,
                onClick = {
                    clipboard.setText(AnnotatedString(currentJson))
                    jsonFeedback = "已复制完整阵列 JSON（${currentJson.lines().size} 行）到剪贴板"
                    FieldLensStore.notifyStatus(jsonFeedback!!)
                },
            )
            ActionChip(
                label = "恢复 4×4 相控阵",
                active = false,
                accent = FieldColors.CyanPrimary,
                onClick = {
                    FieldLensStore.selectPreset(com.bykite.fieldlens.rfengine.ArrayPreset.PA_4X4_5G8)
                    jsonFeedback = "已恢复 4×4 均匀平面相控阵"
                },
            )
        }
        if (jsonFeedback != null) {
            Text(
                text = jsonFeedback!!,
                color = FieldColors.EmeraldOk,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(
            text = "当前活跃阵列完整 JSON（${currentJson.lines().size} 行，可上下滚动）：",
            color = FieldColors.TextSecondary,
            fontSize = 12.sp,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(FieldColors.CardSubtle)
                .padding(10.dp),
        ) {
            Text(
                text = currentJson,
                color = FieldColors.CyanPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp,
            )
        }
    }
}
