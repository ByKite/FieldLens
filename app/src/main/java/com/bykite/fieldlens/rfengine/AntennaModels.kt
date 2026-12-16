package com.bykite.fieldlens.rfengine

/**
 * Pure Kotlin data contracts for FieldLens RF simulation, 3D radiation lobe geometry,
 * polar/Smith analyzer plots, offline AI diagnostics, and custom JSON array specs.
 */

enum class ArrayPreset(
    val id: String,
    val titleZh: String,
    val shortTitle: String,
    val defaultFreqGhz: Float,
    val defaultSpacingLambda: Float,
    val descriptionZh: String,
    val supportsSteering: Boolean = true,
) {
    PA_4X4_5G8(
        id = "pa_4x4",
        titleZh = "4×4 均匀平面相控阵",
        shortTitle = "4×4 相控阵",
        defaultFreqGhz = 5.8f,
        defaultSpacingLambda = 0.50f,
        descriptionZh = "16 单元二维电扫相控阵，直观演示窄主瓣扫描与旁瓣抑制",
    ),
    PA_8X8_28G(
        id = "pa_8x8",
        titleZh = "8×8 毫米波高增益阵",
        shortTitle = "8×8 毫米波",
        defaultFreqGhz = 28.0f,
        defaultSpacingLambda = 0.50f,
        descriptionZh = "64 单元 5G 毫米波笔形波束阵列，超高方向性系数",
    ),
    HALF_WAVE_DIPOLE(
        id = "dipole",
        titleZh = "半波偶极子天线",
        shortTitle = "半波偶极子",
        defaultFreqGhz = 2.4f,
        defaultSpacingLambda = 0.50f,
        descriptionZh = "经典 λ/2 对称振子，水平面全向甜甜圈辐射场（理论 2.15 dBi）",
        supportsSteering = false,
    ),
    YAGI_4EL(
        id = "yagi_4",
        titleZh = "四单元八木定向天线",
        shortTitle = "四单元八木",
        defaultFreqGhz = 0.433f,
        defaultSpacingLambda = 0.25f,
        descriptionZh = "反射器 + 有源振子 + 双引向器，典型端射定向高前后比结构",
        supportsSteering = false,
    ),
    UCA_8EL(
        id = "uca_8",
        titleZh = "8 单元均匀圆阵 (UCA)",
        shortTitle = "8元圆阵",
        defaultFreqGhz = 3.5f,
        defaultSpacingLambda = 0.50f,
        descriptionZh = "360° 方位角对称电扫阵列，适合全向雷达与基站覆盖",
    ),
    TWO_SOURCE_GRATING(
        id = "grating_demo",
        titleZh = "宽间距相干干涉阵 (栅瓣)",
        shortTitle = "宽距线阵",
        defaultFreqGhz = 5.8f,
        defaultSpacingLambda = 1.20f,
        descriptionZh = "d/λ > 1 经典栅瓣溢出实验，直观观察虚假主瓣产生与消除",
    ),
}

enum class WindowFunction(
    val id: String,
    val titleZh: String,
    val shortTitle: String,
) {
    UNIFORM("uniform", "均匀加权 (Uniform)", "均匀"),
    CHEBYSHEV("chebyshev", "切比雪夫 (Dolph-Chebyshev)", "切比雪夫"),
    HAMMING("hamming", "汉明窗 (Hamming)", "汉明"),
    BINOMIAL("binomial", "二项式加权", "二项式"),
}

enum class ScaleMode(val titleZh: String) {
    LOG_DB("对数 dB"),
    LINEAR_POWER("线性场强"),
}

enum class RenderStyle(val titleZh: String) {
    SOLID_GLOW("热力曲面"),
    SOLID_WIRE("曲面网格"),
    WIREFRAME("结构线框"),
}

data class AntennaElement(
    val xLambda: Float,
    val yLambda: Float,
    val zLambda: Float,
    val amplitude: Float,
    val phaseRad: Float,
)

data class SimulationParams @JvmOverloads constructor(
    val preset: ArrayPreset = ArrayPreset.PA_4X4_5G8,
    val frequencyGhz: Float = 5.8f,
    val spacingLambda: Float = 0.50f,
    val steerThetaDeg: Float = 0f,
    val steerPhiDeg: Float = 0f,
    val windowFunction: WindowFunction = WindowFunction.UNIFORM,
    val scaleMode: ScaleMode = ScaleMode.LOG_DB,
    val renderStyle: RenderStyle = RenderStyle.SOLID_GLOW,
    val dynamicRangeDb: Float = 30f,
    val customElements: List<AntennaElement>? = null,
    val customName: String? = null,
    val lesson: Boolean = false,
)

data class PolarSample(
    val angleDeg: Float,
    val normalizedLinear: Float,
    val relativeDb: Float,
)

/** Local XYZ unit directions. The cut starts at target and advances towards peak; target = 0 dB. */
data class LessonReading(
    val targetToPeakDb: Float,
    val probeDb: Float,
    val probeColumns: FloatArray, // normalized complex sums, referenced to the first column
    val outsideDb: Float,
    val peak: FloatArray,
    val target: FloatArray,
    val probe: FloatArray,
    val cut: List<PolarSample>,
    val peakAngleDeg: Float,
    val horizonDeg: Float,
    val passed: Boolean,
)

data class SmithPoint(
    val freqOffsetRatio: Float,
    val gammaReal: Float,
    val gammaImag: Float,
    val vswr: Float,
    val s11Db: Float,
)

data class RfMetrics(
    val directivityDbi: Float,
    val hpbwEPlaneDeg: Float,
    val hpbwHPlaneDeg: Float,
    val peakSidelobeDb: Float,
    val frontSecondaryDb: Float,
    val backPeakDb: Float,
    val hasGratingLobe: Boolean,
    val gratingAtHorizon: Boolean,
    val gratingLobeMarginLambda: Float,
    val activeVswr: Float,
    val activeS11Db: Float,
    val frontToBackDb: Float,
    val elementCount: Int,
)

data class LobeMeshData(
    val positions: FloatArray,      // 3 * vertexCount (x, y, z) in meters, Y-up
    val normals: FloatArray,        // 3 * vertexCount unit outward normals
    val uvs: FloatArray,            // 2 * vertexCount (u = normalized gain 0..1, v = 0.5f)
    val colors: FloatArray,         // 4 * vertexCount RGBA 0..1 thermal color
    val triangleIndices: IntArray,  // 3 * triangleCount CCW outward
    val vertexCount: Int,
    val triangleCount: Int,
    val maxRadiusMeters: Float,
    val mainBeamDirX: Float,        // Unit vector of main lobe peak in Y-up 3D coords
    val mainBeamDirY: Float,
    val mainBeamDirZ: Float,
    val columns: Int,              // azimuth samples including the duplicated seam
)

data class RibbonMeshData(
    val positions: FloatArray,      // 3 * vertexCount (x, y, z) in meters, Y-up
    val triangleIndices: IntArray,  // 3 * triangleCount
    val vertexCount: Int,
    val triangleCount: Int,
)

data class PrincipalCutRibbons(
    val ePlane: RibbonMeshData,
    val hPlane: RibbonMeshData,
)

data class SimulationResult(
    val params: SimulationParams,
    val elements: List<AntennaElement>,
    val metrics: RfMetrics,
    val ePlaneCut: List<PolarSample>, // 0..359 deg (phi = steerPhi, theta sweeps)
    val hPlaneCut: List<PolarSample>, // 0..359 deg (azimuthal cut through peak / equator)
    val smithCurve: List<SmithPoint>, // Frequency sweep around f0 for Smith chart
    val mesh: LobeMeshData,
    val lesson: LessonReading? = null,
)

enum class DiagnosticSeverity {
    OK,
    WARNING,
    CRITICAL,
}

data class RfDiagnostic(
    val id: String,
    val severity: DiagnosticSeverity,
    val titleZh: String,
    val explanationZh: String,
    val actionLabelZh: String? = null,
    val fixParams: ((SimulationParams) -> SimulationParams)? = null,
)

data class GuidedChallenge(
    val id: String,
    val index: Int,
    val titleZh: String,
    val scenarioZh: String,
    val goalSummaryZh: String,
    val initialParams: SimulationParams,
    val hintZh: String,
    val evaluate: (SimulationResult) -> ChallengeEvaluation,
)

data class ChallengeEvaluation(
    val passed: Boolean,
    val score: Int, // 0..100
    val checklist: List<Pair<String, Boolean>>,
    val feedbackZh: String,
)
