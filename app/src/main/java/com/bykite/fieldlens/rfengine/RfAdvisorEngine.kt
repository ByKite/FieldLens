package com.bykite.fieldlens.rfengine

import java.util.Locale
import kotlin.math.abs

/**
 * Pure Kotlin Offline AI RF Engineering Diagnostics, Guided RF Lab Challenges,
 * and Open-Source Custom JSON Array Serializer/Parser (zero Android dependencies).
 */
object RfAdvisorEngine {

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
                    explanationZh = "当前阵元电间距 d=${"%.2f".format(params.spacingLambda)}λ 超出无栅瓣判据上限 " +
                        "d_max = λ/(1+|sin θ₀|) = ${"%.2f".format(m.gratingLobeMarginLambda)}λ，空间出现虚假高增益主瓣，严重分散发射功率并引发同频干扰。",
                    actionLabelZh = "一键收敛间距至 ${"%.2f".format(safeD)}λ",
                    fixParams = { p -> p.copy(spacingLambda = safeD) },
                )
            )
        }

        // 2. High Sidelobe Warning (on steerable arrays)
        if ((params.preset.supportsSteering || params.customElements != null) &&
            m.peakSidelobeDb > -16.5f &&
            params.windowFunction == WindowFunction.UNIFORM
        ) {
            list.add(
                RfDiagnostic(
                    id = "high_sidelobe",
                    severity = DiagnosticSeverity.WARNING,
                    titleZh = "旁瓣电平偏高 (SLL = ${"%.1f".format(m.peakSidelobeDb)} dB)",
                    explanationZh = "均匀幅度激励下矩形阵列第一旁瓣理论值约 -13.2 dB，易受邻道强干扰。改用 Dolph-Chebyshev 加权可在小幅展宽主瓣的代价下将等纹波旁瓣压低至 -22 dB 以下。",
                    actionLabelZh = "切换切比雪夫加权 (-25 dB)",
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
                    titleZh = "大角度扫描展宽与失配 (θ₀ = ${"%.0f".format(params.steerThetaDeg)}°)",
                    explanationZh = "相控阵大角电扫时有效口径按 cos θ₀ 投影缩减，波束显著展宽且单元互耦引发有源阻抗漂移（当前 VSWR=${"%.2f".format(m.activeVswr)}）。",
                    actionLabelZh = "回退扫描角至 ${"%.0f".format(moderated)}°",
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
                    titleZh = "有源驻波比偏高 (VSWR = ${"%.2f".format(m.activeVswr)})",
                    explanationZh = "当前端口反射系数 |Γ| 偏大（S11=${"%.1f".format(m.activeS11Db)} dB），建议优化阵元电间距至 0.50λ 附近并控制扫描角在 ±40° 以内。",
                    actionLabelZh = "一键恢复标准 0.50λ 匹配态",
                    fixParams = { p -> p.copy(spacingLambda = 0.50f, steerThetaDeg = p.steerThetaDeg.coerceIn(-35f, 35f)) },
                )
            )
        }

        // 5. Healthy Summary Card
        if (list.isEmpty()) {
            list.add(
                RfDiagnostic(
                    id = "rf_healthy",
                    severity = DiagnosticSeverity.OK,
                    titleZh = "辐射场与阻抗匹配状态优良",
                    explanationZh = "无栅瓣溢出，方向性系数 D₀ = ${"%.1f".format(m.directivityDbi)} dBi，" +
                        "最高旁瓣 SLL = ${"%.1f".format(m.peakSidelobeDb)} dB，端口驻波比 VSWR = ${"%.2f".format(m.activeVswr)}（S11 = ${"%.1f".format(m.activeS11Db)} dB），满足常规射频链路指标。",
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
            scenarioZh = "某 5.8 GHz 线性相控阵因机械布板过宽（d = 1.25λ）在 25° 扫描时出现严重空间栅瓣，请调优参数彻底消除栅瓣并维持主瓣指向与良好匹配。",
            goalSummaryZh = "无栅瓣溢出 + D₀ ≥ 8.0 dBi + VSWR ≤ 2.2",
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
                val c3 = m.activeVswr <= 2.2f
                val checks = listOf(
                    "保持线性栅瓣实验阵且 |θ₀| ≥ 15° (当前 ${"%.0f".format(Locale.US, abs(p.steerThetaDeg))}°)" to c0,
                    "消除空间栅瓣溢出" to c1,
                    "主瓣方向性 D₀ ≥ 8.0 dBi (当前 ${"%.1f".format(Locale.US, m.directivityDbi)})" to c2,
                    "端口驻波比 VSWR ≤ 2.2 (当前 ${"%.2f".format(Locale.US, m.activeVswr)})" to c3,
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
            goalSummaryZh = "扫描角 θ₀ ∈ [20°, 40°] + SLL ≤ -20 dB + D₀ ≥ 17 dBi",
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
                    "最高旁瓣 SLL ≤ -20.0 dB (当前 ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB)" to c2,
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
            titleZh = "实验 3：高增益抗失配综合调优",
            scenarioZh = "4×4 相控阵当前处于大角扫描（55°）+ 偏大间距（0.65λ）的恶劣失配工况，请综合调优角度、间距与加权窗，恢复高增益与低驻波比。",
            goalSummaryZh = "VSWR ≤ 1.8 + SLL ≤ -18 dB + 无栅瓣 + D₀ ≥ 13 dBi",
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
                val c1 = m.activeVswr <= 1.8f
                val c2 = m.peakSidelobeDb <= -18.0f
                val c3 = !m.hasGratingLobe && m.directivityDbi >= 13.0f
                val checks = listOf(
                    "保持 4×4 平面相控阵拓扑" to c0,
                    "有源驻波比 VSWR ≤ 1.80 (当前 ${"%.2f".format(Locale.US, m.activeVswr)})" to c1,
                    "最高旁瓣 SLL ≤ -18.0 dB (当前 ${"%.1f".format(Locale.US, m.peakSidelobeDb)} dB)" to c2,
                    "无栅瓣且 D₀ ≥ 13.0 dBi (当前 ${"%.1f".format(Locale.US, m.directivityDbi)} dBi)" to c3,
                )
                val score = (if (c0) 15 else 0) + (if (c1) 30 else 0) + (if (c2) 30 else 0) + (if (c3) 25 else 0)
                val passed = c0 && c1 && c2 && c3
                ChallengeEvaluation(
                    passed = passed,
                    score = score,
                    checklist = checks,
                    feedbackZh = if (passed) "通关成功！相控阵已恢复低驻波、低旁瓣的最佳综合工况。" else "提示：在 4×4 相控阵上留意右侧 Smith 圆图红点是否落入绿色 VSWR=2 虚线圆内。",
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

    fun exportElementsToJson(name: String, elements: List<AntennaElement>): String {
        val escapedName = name.replace("\\", "\\\\").replace("\"", "\\\"")
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"name\": \"").append(escapedName).append("\",\n")
        sb.append("  \"elements\": [\n")
        elements.forEachIndexed { idx, el ->
            val phaseDeg = el.phaseRad * (180.0 / kotlin.math.PI)
            sb.append("    {")
                .append("\"x\": ").append(String.format(Locale.US, "%.3f", el.xLambda)).append(", ")
                .append("\"y\": ").append(String.format(Locale.US, "%.3f", el.yLambda)).append(", ")
                .append("\"z\": ").append(String.format(Locale.US, "%.3f", el.zLambda)).append(", ")
                .append("\"amp\": ").append(String.format(Locale.US, "%.3f", el.amplitude)).append(", ")
                .append("\"phaseDeg\": ").append(String.format(Locale.US, "%.1f", phaseDeg))
                .append("}")
            if (idx < elements.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("  ]\n}")
        return sb.toString()
    }

    /**
     * Pure Kotlin JSON parser for FieldLens Array Spec v1 (no Android org.json dependency).
     */
    fun parseCustomArrayJson(json: String): Result<Pair<String, List<AntennaElement>>> {
        return runCatching {
            val nameRegex = Regex("\"name\"\\s*:\\s*\"([^\"]{1,64})\"")
            val name = nameRegex.find(json)?.groupValues?.get(1)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "Custom Array"

            val arrayBlockRegex = Regex("\"elements\"\\s*:\\s*\\[(.*?)]", setOf(RegexOption.DOT_MATCHES_ALL))
            val block = arrayBlockRegex.find(json)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("缺少 elements 数组字段")

            val objRegex = Regex("\\{([^{}]+)}")
            val numRegex = { key: String -> Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)") }
            val rx = numRegex("x")
            val ry = numRegex("y")
            val rz = numRegex("z")
            val ramp = numRegex("amp")
            val rph = numRegex("phaseDeg")

            val parsed = mutableListOf<AntennaElement>()
            for (m in objRegex.findAll(block)) {
                val body = m.groupValues[1]
                val x = rx.find(body)?.groupValues?.get(1)?.toFloatOrNull()
                    ?: throw IllegalArgumentException("振子缺少有效数值 x")
                val y = ry.find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
                val z = rz.find(body)?.groupValues?.get(1)?.toFloatOrNull()
                    ?: throw IllegalArgumentException("振子缺少有效数值 z")
                val amp = ramp.find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 1f
                val phaseDeg = rph.find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f

                if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !amp.isFinite() || !phaseDeg.isFinite()) {
                    throw IllegalArgumentException("阵元参数包含非法数值")
                }
                if (amp < 0f || amp > 10f) {
                    throw IllegalArgumentException("振子幅度 amp 超出范围 [0, 10]")
                }
                parsed.add(
                    AntennaElement(
                        xLambda = x.coerceIn(-10f, 10f),
                        yLambda = y.coerceIn(-10f, 10f),
                        zLambda = z.coerceIn(-10f, 10f),
                        amplitude = amp,
                        phaseRad = (phaseDeg * kotlin.math.PI / 180.0).toFloat(),
                    )
                )
            }
            if (parsed.isEmpty() || parsed.size > 128) {
                throw IllegalArgumentException("阵元数量需在 1..128 之间，当前为 ${parsed.size}")
            }
            name to parsed
        }
    }
}
