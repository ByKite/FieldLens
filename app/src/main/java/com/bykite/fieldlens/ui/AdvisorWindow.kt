package com.bykite.fieldlens.ui

import android.content.ClipData
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.bykite.fieldlens.FieldLensStore
import com.bykite.fieldlens.FieldLensUiState
import com.bykite.fieldlens.rfengine.*
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class Lab(val label: String) { DIAGNOSIS("实时诊断"), EXPERIMENT("实验挑战"), ARRAY("阵列 JSON") }

@Composable
fun AdvisorWindow(modifier: Modifier = Modifier) {
    val state by FieldLensStore.uiState.collectAsState()
    if (state.result.lesson != null) return LessonTheory(state, modifier)
    var tab by remember { mutableStateOf(if (state.activeChallengeIndex == null) Lab.DIAGNOSIS else Lab.EXPERIMENT) }
    Panel(modifier) {
        Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            Label("射频实验助教", Ink.white, Type.title, strong = true)
            Label("离线规则", Ink.muted, Type.small, Modifier.weight(1f))
            Lab.entries.forEach { item ->
                Key(item.label, active = tab == item) { tab = item }
            }
        }
        Rule()
        when (tab) {
            Lab.DIAGNOSIS -> Diagnostics(state)
            Lab.EXPERIMENT -> Challenges(state)
            Lab.ARRAY -> ArrayLab(state)
        }
    }
}

@Composable
private fun Diagnostics(state: FieldLensUiState) {
    val p = state.params
    val m = state.result.metrics
    val diagnostics = state.diagnostics
    val ids = diagnostics.map { it.id }
    var index by remember(ids) { mutableIntStateOf(0) }
    val d = diagnostics[index]
    val color = when (d.severity) {
        DiagnosticSeverity.CRITICAL -> Ink.fault
        DiagnosticSeverity.WARNING -> Ink.amber
        DiagnosticSeverity.OK -> Ink.soft
    }
    val target = d.fixParams?.invoke(p)
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), gap) {
            Label(when (d.id) {
                "grating_lobe" -> "出现栅瓣"
                "high_sidelobe" -> "旁瓣电平偏高"
                "large_scan_angle" -> "大角度扫描"
                "vswr_mismatch" -> "匹配示例"
                else -> "当前没有调参建议"
            }, color, Type.title, strong = true)
            Label(when (d.id) {
                "grating_lobe" -> if (m.gratingAtHorizon) "副本中心与可见圆相切。贴片单元在地平线响应为零，仍需检查附近方向。" else "阵元相隔过远，多个方向满足同相叠加条件。先缩短间距，再考虑加权。保守参考 ${m.gratingLobeMarginLambda.fmt(2)}λ 并非判定阈值。"
                "large_scan_angle" -> "大角度电扫让有效口径变小，主瓣可能展宽。减小俯仰角后核对 第一剖面宽度和方向性。"
                "rf_healthy" -> when {
                    p.isDipole -> "半波振子沿轴向辐射为零，水平面全向。此处不报告独立旁瓣。"
                    state.reference != null && p.windowFunction != state.reference.params.windowFunction ->
                        "对照分析仪里的 A 和 B。旁瓣变化的同时，主瓣宽度与方向性也会改变。"
                    else -> d.explanationZh
                }
                else -> d.explanationZh
            }, Ink.soft, Type.body, lines = 4)
            state.comparison?.let { Label(it, Ink.cyan, Type.label, lines = 2) }
            if (diagnostics.size > 1) Key("下一项诊断   ${index + 1} / ${diagnostics.size}") { index = (index + 1) % diagnostics.size }
        }
        Column(Modifier.width(328.dp).background(Ink.canvas, wellShape).padding(14.dp), gap) {
            Label(when (d.id) {
                "grating_lobe" -> "间距   ${p.spacingLambda.fmt(2)}λ → ${target!!.spacingLambda.fmt(2)}λ"
                "high_sidelobe" -> "次峰   ${m.peakSidelobeDb.fmt()} dB"
                "large_scan_angle" -> "θ₀   ${p.steerThetaDeg.fmt(0)}° → ${target!!.steerThetaDeg.fmt(0)}°"
                "vswr_mismatch" -> "VSWR   ${m.activeVswr.fmt(2)} · 示例"
                else -> "D₀   ${m.directivityDbi.fmt()} dBi"
            }, Ink.white, Type.section, mono = true)
            Label("Ⅰ 宽 ${m.hpbwEPlaneDeg.fmt(0)}°   Ⅱ 宽 ${m.hpbwHPlaneDeg.fmt(0)}°", Ink.soft, Type.body, mono = true)
            Label("全空间次峰为采样估计", Ink.soft, Type.label)
            if (d.actionLabelZh != null) {
                Key(d.actionLabelZh, Modifier.fillMaxWidth(), primary = true) { FieldLensStore.applyDiagnosticFix(d) }
            } else if (state.reference != null) {
                Key("恢复参考参数", Modifier.fillMaxWidth()) { FieldLensStore.restoreReference() }
            }
        }
    }
}

@Composable
private fun Challenges(state: FieldLensUiState) {
    val all = FieldLensStore.challenges
    val active = state.activeChallengeIndex
    val eval = state.challengeEvaluation
    if (active == null || eval == null) {
        Column(Modifier.verticalScroll(rememberScrollState()), gap) {
            all.forEachIndexed { i, lesson ->
                Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically) {
                    Label("0${lesson.index}", Ink.cyan, Type.section, mono = true)
                    Column(Modifier.weight(1f)) {
                        Label(lesson.titleZh.substringAfter('：'), Ink.white, Type.body, strong = true)
                        Label(lesson.goalSummaryZh, Ink.soft, Type.small)
                    }
                    Key("开始实验 ${lesson.index}") { FieldLensStore.startChallenge(i) }
                }
            }
            Label("Smith 仅为独立示例。开始实验会载入指定阵型，并清除参考 A。", Ink.muted, Type.small)
        }
    } else {
        val lesson = all[active]
        val status by animateColorAsState(if (eval.passed) Ink.pass else Ink.cyan, tween(220), label = "check")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), gap) {
                Label(lesson.titleZh, Ink.white, Type.section, strong = true, lines = 2)
                Label("${if (eval.passed) "已通过" else "进行中"}   ${eval.score} / 100", status, Type.section, mono = true)
                Label(if (eval.passed) "所有分项均已达标。" else lesson.hintZh, Ink.soft, Type.label, lines = 4)
                Row(horizontalArrangement = gap) {
                    Key("重新开始") { FieldLensStore.startChallenge(active) }
                    Key("退出挑战") { FieldLensStore.exitChallenge() }
                }
            }
            Column(Modifier.weight(1.45f).verticalScroll(rememberScrollState()), gap) {
                Label("分项判定   /   不使用阻抗估计", Ink.muted, Type.small)
                for ((item, ok) in eval.checklist) {
                    Row(horizontalArrangement = gap) {
                        Label(if (ok) "通过" else "待调", if (ok) Ink.pass else Ink.amber, Type.small)
                        Label(item, Ink.white, Type.label, lines = 3)
                    }
                }
            }
        }
    }
}

private val boundaryExample by lazy {
    RfAdvisorEngine.exportElementsToJson("16×8 双轴平面阵", List(128) { i ->
        AntennaElement((i % 16 - 7.5f) * .5f, 0f, (i / 16 - 3.5f) * .5f, 1f, 0f)
    })
}

@Composable
private fun ColumnScope.ArrayLab(state: FieldLensUiState) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val name = state.params.customName ?: state.params.preset.titleZh
    val elements = state.params.customElements ?: state.result.elements
    val preview = if (state.autoSweepEnabled) null else remember(name, elements) {
        RfAdvisorEngine.exportElementsToJson(name, elements)
    }
    var message by remember { mutableStateOf("v1 · 坐标单位 λ，最多 128 阵元") }
    var failed by remember { mutableStateOf(false) }
    fun report(text: String, error: Boolean = false) { failed = error; message = text }
    fun load(text: String) {
        if (FieldLensStore.importCustomJson(text)) report("已导入自定义阵列")
        else report(FieldLensStore.uiState.value.statusMessage ?: "解析失败，已保留当前实验", true)
    }
    fun accessClipboard(action: suspend () -> Unit) {
        scope.launch {
            try { action() } catch (e: CancellationException) { throw e }
            catch (_: Exception) { report("剪贴板不可用，请先聚焦实验台再重试", true) }
        }
    }
    Row(horizontalArrangement = gap) {
        Key("导入示例") { load(RfAdvisorEngine.sampleCustomJson) }
        Key("128 阵元") { load(boundaryExample) }
        Key("剪贴板导入", primary = true) {
            accessClipboard {
                val text = clipboard.getClipEntry()?.clipData?.getItemAt(0)?.text
                if (text.isNullOrBlank()) report("剪贴板中没有 JSON 文本", true) else load(text.toString())
            }
        }
        Key("复制完整 JSON") {
            accessClipboard {
                val json = preview ?: RfAdvisorEngine.exportElementsToJson(name, elements)
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("FieldLens Array Spec v1", json)))
                report("已复制完整 JSON · ${elements.size} 阵元")
            }
        }
        Key("恢复 4×4") {
            FieldLensStore.selectPreset(ArrayPreset.PA_4X4_5G8)
            report("已恢复 4×4 预设")
        }
    }
    Row(Modifier.weight(1f), gap) {
        Column(Modifier.width(204.dp), tight, Alignment.CenterHorizontally) {
            Label(name, Ink.white, Type.body, strong = true)
            Topology(elements, Modifier.fillMaxWidth().weight(1f))
            Label("XZ 投影   ·   ${elements.size} 阵元", Ink.soft, Type.small)
        }
        Column(Modifier.weight(1f), tight) {
            Label(message, if (failed) Ink.fault else Ink.soft, Type.label, lines = 2)
            Box(Modifier.fillMaxSize().background(Ink.canvas, wellShape).padding(10.dp)
                .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
                Text(preview ?: "扫描中 · 停扫后预览，复制可取当前快照", color = Ink.soft, fontSize = Type.small,
                    fontFamily = FontFamily.Monospace, softWrap = false)
            }
        }
    }
}
