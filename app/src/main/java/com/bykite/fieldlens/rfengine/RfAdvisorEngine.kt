package com.bykite.fieldlens.rfengine

import java.util.Locale
import kotlin.math.abs

/**
 * Pure Kotlin Offline AI RF Engineering Diagnostics, Guided RF Lab Challenges,
 * and Open-Source Custom JSON Array Serializer/Parser (zero Android dependencies).
 */
object RfAdvisorEngine {

    fun compare(before: SimulationResult, after: SimulationResult): String? {
        val p = before.params
        val q = after.params
        if (p.customElements != null || !p.preset.supportsSteering || p == q) return null
        val a = before.metrics
        val b = after.metrics
        return when {
            p.copy(windowFunction = q.windowFunction) == q ->
                "%s → %s · 次峰 %.1f → %.1f dB · 第一剖面 HPBW %.1f° → %.1f°".format(
                    Locale.US, p.windowFunction.shortTitle, q.windowFunction.shortTitle,
                    a.peakSidelobeDb, b.peakSidelobeDb, a.hpbwEPlaneDeg, b.hpbwEPlaneDeg
                )
            a.hasGratingLobe != b.hasGratingLobe && p.copy(spacingLambda = q.spacingLambda) == q ->
                "间距 %.2fλ → %.2fλ · %s · 方向性 %.1f → %.1f dBi".format(
                    Locale.US, p.spacingLambda, q.spacingLambda,
                    if (b.hasGratingLobe) "出现栅瓣" else "栅瓣消除", a.directivityDbi, b.directivityDbi
                )
            else -> null
        }
    }

    fun diagnose(result: SimulationResult): List<RfDiagnostic> {
        val params = result.params
        val m = result.metrics
        val list = mutableListOf<RfDiagnostic>()

        // 1. Grating Lobe Critical Alert
        if (m.hasGratingLobe) {
            val safeD = (m.gratingLobeMarginLambda * 0.92f).coerceIn(0.42f, 0.50f)
            list.add(
                RfDiagnostic(
                    id = "grating_lobe",
                    severity = DiagnosticSeverity.CRITICAL,
                    titleZh = "检测到空间栅瓣溢出 (Grating Lobe)",
                    explanationZh = "间距 ${"%.2f".format(Locale.US, params.spacingLambda)}λ，超过保守参考值 ${"%.2f".format(Locale.US, m.gratingLobeMarginLambda)}λ。先缩小间距消除栅瓣，再调加权压低旁瓣。",
                    actionLabelZh = "一键收敛间距至 ${"%.2f".format(Locale.US, safeD)}λ",
                    fixParams = { p -> p.copy(spacingLambda = safeD) },
                )
            )
        }

        // 2. High Sidelobe Warning (on steerable arrays)
        if (!m.hasGratingLobe && params.preset.supportsSteering && params.customElements == null &&
            m.peakSidelobeDb > -16.5f &&
            params.windowFunction == WindowFunction.UNIFORM
        ) {
            list.add(
                RfDiagnostic(
                    id = "high_sidelobe",
                    severity = DiagnosticSeverity.WARNING,
                    titleZh = "全空间次峰偏高 (次峰 = ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB)",
                    explanationZh = "切比雪夫加权通常能压低旁瓣，但主瓣可能变宽。切换后对比 次峰 和半功率波束宽度（HPBW）。",
                    actionLabelZh = "切换切比雪夫加权",
                    fixParams = { p -> p.copy(windowFunction = WindowFunction.CHEBYSHEV) },
                )
            )
        }

        // 3. Large Scan Angle Beam Broadening & Scan Blindness
        if ((params.preset.supportsSteering || params.customElements != null) && abs(params.steerThetaDeg) > 45f) {
            val moderated = if (params.steerThetaDeg >= 0f) 30f else -30f
            list.add(
                RfDiagnostic(
                    id = "large_scan_angle",
                    severity = DiagnosticSeverity.WARNING,
                    titleZh = "大角度扫描展宽 (θ₀ = ${"%.0f".format(Locale.US, params.steerThetaDeg)}°)",
                    explanationZh = "相控阵大角电扫时有效口径按 cos θ₀ 投影缩减，第一剖面当前宽度 ${"%.1f".format(Locale.US, m.hpbwEPlaneDeg)}°。",
                    actionLabelZh = "回退扫描角至 ${"%.0f".format(Locale.US, moderated)}°",
                    fixParams = { p -> p.copy(steerThetaDeg = moderated) },
                )
            )
        }

        // 4. Impedance Mismatch Warning
        if (m.activeVswr > 2.0f && list.none { it.id == "large_scan_angle" }) {
            list.add(
                RfDiagnostic(
                    id = "vswr_mismatch",
                    severity = DiagnosticSeverity.WARNING,
                    titleZh = "匹配示例读数偏高 (VSWR = ${"%.2f".format(Locale.US, m.activeVswr)})",
                    explanationZh = "当前端口反射系数 |Γ| 偏大（S11=${"%.1f".format(Locale.US, m.activeS11Db)} dB），只用于演示阻抗圆图，不能推断实际匹配。",
                )
            )
        }

        // 5. Healthy Summary Card
        if (list.isEmpty()) {
            list.add(
                RfDiagnostic(
                    id = "rf_healthy",
                    severity = DiagnosticSeverity.OK,
                    titleZh = "当前没有调参建议",
                    explanationZh = "方向性系数 D₀ = ${"%.1f".format(Locale.US, m.directivityDbi)} dBi，" +
                        "全空间次峰 = ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB。",
                )
            )
        }

        return list
    }

    val challenges: List<GuidedChallenge> = listOf(
        GuidedChallenge(
            id = "lab_1_grating",
            index = 1,
            titleZh = "实验 1：消除相控阵栅瓣溢出",
            scenarioZh = "某 5.8 GHz 线性相控阵因机械布板过宽（d = 1.25λ）在 25° 扫描时出现严重空间栅瓣，请调优参数彻底消除栅瓣并维持设定方向。",
            goalSummaryZh = "无栅瓣溢出 + D₀ ≥ 8.0 dBi + 保持 25° / 0°",
            initialParams = SimulationParams(
                preset = ArrayPreset.TWO_SOURCE_GRATING,
                frequencyGhz = 5.8f,
                spacingLambda = 1.25f,
                steerThetaDeg = 25f,
                steerPhiDeg = 0f,
                windowFunction = WindowFunction.UNIFORM,
            ),
            hintZh = "将阵元电间距 d/λ 调低至 0.48λ ~ 0.55λ 区间（满足 d < λ/(1+|sin θ₀|)）。",
            evaluate = { res ->
                val p = res.params
                val m = res.metrics
                val c0 = p.customElements == null && p.preset == ArrayPreset.TWO_SOURCE_GRATING && abs(p.steerThetaDeg) >= 15f
                val c1 = !m.hasGratingLobe
                val c2 = m.directivityDbi >= 8.0f
                val c3 = p.steerThetaDeg == 25f && p.steerPhiDeg == 0f
                val checks = listOf(
                    "保持线性栅瓣实验阵且 |θ₀| ≥ 15° (当前 ${"%.0f".format(Locale.US, abs(p.steerThetaDeg))}°)" to c0,
                    "消除空间栅瓣溢出" to c1,
                    "主瓣方向性 D₀ ≥ 8.0 dBi (当前 ${"%.1f".format(Locale.US, m.directivityDbi)})" to c2,
                    "保留扫描设定 25° / 0°" to c3,
                )
                val score = (if (c0) 20 else 0) + (if (c1) 40 else 0) + (if (c2) 20 else 0) + (if (c3) 20 else 0)
                val passed = c0 && c1 && c2 && c3
                ChallengeEvaluation(
                    passed = passed,
                    score = score,
                    checklist = checks,
                    feedbackZh = if (passed) "通关成功！虚假栅瓣已完全收敛，主瓣能量高度集中。" else if (!c0) "请保持在「宽间距相干干涉阵」拓扑下并维持 |θ₀| ≥ 15° 扫描角完成调优。" else "提示：观察 3D 体积窗中的对称副主瓣，缩小阵元电间距 d/λ。",
                )
            },
        ),
        GuidedChallenge(
            id = "lab_2_mmwave_sll",
            index = 2,
            titleZh = "实验 2：5G 毫米波低旁瓣波束成形",
            scenarioZh = "在 28 GHz 8×8 毫米波阵列上，需要将笔形主瓣电扫至 20°~40° 覆盖目标扇区，同时将最高旁瓣抑制到 -20 dB 以下避免干扰相邻基站。",
            goalSummaryZh = "扫描角 θ₀ ∈ [20°, 40°] + 次峰 ≤ -20 dB + D₀ ≥ 17 dBi",
            initialParams = SimulationParams(
                preset = ArrayPreset.PA_8X8_28G,
                frequencyGhz = 28.0f,
                spacingLambda = 0.50f,
                steerThetaDeg = 0f,
                steerPhiDeg = 0f,
                windowFunction = WindowFunction.UNIFORM,
            ),
            hintZh = "把俯仰扫描角 θ₀ 调至 25° 左右，并将幅度窗函数切换为「切比雪夫」或「汉明」。",
            evaluate = { res ->
                val p = res.params
                val m = res.metrics
                val c0 = p.customElements == null && p.preset == ArrayPreset.PA_8X8_28G
                val c1 = abs(p.steerThetaDeg) in 20f..40f
                val c2 = m.peakSidelobeDb <= -20.0f
                val c3 = m.directivityDbi >= 17.0f && !m.hasGratingLobe
                val checks = listOf(
                    "保持 8×8 毫米波阵列拓扑" to c0,
                    "电扫俯仰角 |θ₀| ∈ [20°, 40°] (当前 ${"%.0f".format(Locale.US, abs(p.steerThetaDeg))}°)" to c1,
                    "全空间次峰 ≤ -20.0 dB (当前 ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB)" to c2,
                    "方向性 D₀ ≥ 17.0 dBi 且无栅瓣 (当前 ${"%.1f".format(Locale.US, m.directivityDbi)} dBi)" to c3,
                )
                val score = (if (c0) 15 else 0) + (if (c1) 25 else 0) + (if (c2) 35 else 0) + (if (c3) 25 else 0)
                val passed = c0 && c1 && c2 && c3
                ChallengeEvaluation(
                    passed = passed,
                    score = score,
                    checklist = checks,
                    feedbackZh = if (passed) "通关成功！5G 毫米波低旁瓣定向波束已达标。" else "提示：在 8×8 毫米波阵列上同时调整 θ₀ 扫描角与切比雪夫幅度加权。",
                )
            },
        ),
        GuidedChallenge(
            id = "lab_3_impedance",
            index = 3,
            titleZh = "实验 3：方向性与次峰调优",
            scenarioZh = "4×4 相控阵当前处于大角扫描（55°）+ 偏大间距（0.65λ），请调节间距与加权窗，在保留斜扫的同时降低次峰。",
            goalSummaryZh = "扫描角 20°–35° + 次峰 ≤ -18 dB + 无栅瓣 + D₀ ≥ 13 dBi",
            initialParams = SimulationParams(
                preset = ArrayPreset.PA_4X4_5G8,
                frequencyGhz = 5.8f,
                spacingLambda = 0.65f,
                steerThetaDeg = 55f,
                steerPhiDeg = 15f,
                windowFunction = WindowFunction.UNIFORM,
            ),
            hintZh = "将间距收敛至 0.50λ、控制扫描角 ≤ 35° 并开启切比雪夫或汉明加权。",
            evaluate = { res ->
                val p = res.params
                val m = res.metrics
                val c0 = p.customElements == null && p.preset == ArrayPreset.PA_4X4_5G8
                val c1 = abs(p.steerThetaDeg) in 20f..35f
                val c2 = m.peakSidelobeDb <= -18.0f
                val c3 = !m.hasGratingLobe && m.directivityDbi >= 13.0f
                val checks = listOf(
                    "保持 4×4 平面相控阵拓扑" to c0,
                    "保持斜扫 20° ≤ |θ₀| ≤ 35°" to c1,
                    "全空间次峰 ≤ -18.0 dB (当前 ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB)" to c2,
                    "无栅瓣且 D₀ ≥ 13.0 dBi (当前 ${"%.1f".format(Locale.US, m.directivityDbi)} dBi)" to c3,
                )
                val score = (if (c0) 15 else 0) + (if (c1) 30 else 0) + (if (c2) 30 else 0) + (if (c3) 25 else 0)
                val passed = c0 && c1 && c2 && c3
                ChallengeEvaluation(
                    passed = passed,
                    score = score,
                    checklist = checks,
                    feedbackZh = if (passed) "通关成功！斜扫方向性与次峰电平均已达标。" else "先将扫描角调回 25°，再比较幅度窗对次峰与方向性的影响。",
                )
            },
        ),
    )

    val sampleCustomJson: String = """
        {
          "name": "6元六边形环形阵 (Custom)",
          "elements": [
            {"x": 0.50, "y": 0.00, "z": 0.00, "amp": 1.00, "phaseDeg": 0.0},
            {"x": 0.25, "y": 0.00, "z": 0.43, "amp": 1.00, "phaseDeg": 0.0},
            {"x": -0.25, "y": 0.00, "z": 0.43, "amp": 1.00, "phaseDeg": 0.0},
            {"x": -0.50, "y": 0.00, "z": 0.00, "amp": 1.00, "phaseDeg": 0.0},
            {"x": -0.25, "y": 0.00, "z": -0.43, "amp": 1.00, "phaseDeg": 0.0},
            {"x": 0.25, "y": 0.00, "z": -0.43, "amp": 1.00, "phaseDeg": 0.0}
          ]
        }
    """.trimIndent()

    fun exportElementsToJson(name: String, elements: List<AntennaElement>): String =
        ArraySpec.encode(name, elements)

    fun parseCustomArrayJson(json: String): Result<Pair<String, List<AntennaElement>>> =
        runCatching { ArraySpec.decode(json) }
}
