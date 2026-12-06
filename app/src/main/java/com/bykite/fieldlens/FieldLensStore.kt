package com.bykite.fieldlens

import android.util.Log
import com.bykite.fieldlens.rfengine.ArrayPreset
import com.bykite.fieldlens.rfengine.ChallengeEvaluation
import com.bykite.fieldlens.rfengine.GuidedChallenge
import com.bykite.fieldlens.rfengine.RenderStyle
import com.bykite.fieldlens.rfengine.RfAdvisorEngine
import com.bykite.fieldlens.rfengine.RfDiagnostic
import com.bykite.fieldlens.rfengine.RfPhysicsEngine
import com.bykite.fieldlens.rfengine.ScaleMode
import com.bykite.fieldlens.rfengine.SimulationParams
import com.bykite.fieldlens.rfengine.SimulationResult
import com.bykite.fieldlens.rfengine.WindowFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

enum class VolumeCameraPreset(val titleZh: String, val pitchDeg: Float, val yawDeg: Float) {
    ISO("立体视角", -24f, 35f),
    E_PLANE("E面正视", 0f, 0f),
    H_PLANE("H面侧视", 0f, 90f),
    TOP_DOWN("俯视阵列", -82f, 0f),
}

data class FieldLensUiState(
    val params: SimulationParams,
    val result: SimulationResult,
    val diagnostics: List<RfDiagnostic>,
    val autoSweepEnabled: Boolean = false,
    val showCutRings: Boolean = true,
    val showBeamVector: Boolean = true,
    val showFloatingBadge: Boolean = false,
    val cameraPreset: VolumeCameraPreset = VolumeCameraPreset.ISO,
    val cameraPresetRevision: Long = 0L,
    val activeChallengeIndex: Int? = null,
    val challengeEvaluation: ChallengeEvaluation? = null,
    val statusMessage: String? = null,
    val simulationCount: Long = 1L,
    val uptimeSeconds: Long = 0L,
)

/**
 * Shared singleton reactive store synchronizing all 4 PICO OS 6 spatial windows
 * (Main Control Panel, 3D Volumetric Lobe Stage, Polar/Smith Analyzer, AI RF Advisor).
 */
object FieldLensStore {
    private const val TAG = "FieldLens"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val initialParams = SimulationParams(
        preset = ArrayPreset.PA_4X4_5G8,
        frequencyGhz = 5.8f,
        spacingLambda = 0.50f,
        steerThetaDeg = 18f,
        steerPhiDeg = 25f,
        windowFunction = WindowFunction.UNIFORM,
        scaleMode = ScaleMode.LOG_DB,
        renderStyle = RenderStyle.SOLID_GLOW,
    )
    private val initialResult = RfPhysicsEngine.simulate(initialParams)
    private val initialDiagnostics = RfAdvisorEngine.diagnose(initialResult)

    private val _paramsFlow = MutableStateFlow(initialParams)
    private val _uiState = MutableStateFlow(
        FieldLensUiState(
            params = initialParams,
            result = initialResult,
            diagnostics = initialDiagnostics,
        )
    )
    val uiState: StateFlow<FieldLensUiState> = _uiState.asStateFlow()

    val challenges: List<GuidedChallenge> get() = RfAdvisorEngine.challenges

    private var sweepJob: Job? = null
    private var sweepPhaseRad: Double = 0.0
    private val startTimeMs = System.currentTimeMillis()

    init {
        scope.launch {
            _paramsFlow.collectLatest { params ->
                val res = RfPhysicsEngine.simulate(params)
                val diags = RfAdvisorEngine.diagnose(res)
                _uiState.update { current ->
                    val challengeEval = current.activeChallengeIndex?.let { idx ->
                        challenges.getOrNull(idx)?.evaluate?.invoke(res)
                    }
                    current.copy(
                        params = params,
                        result = res,
                        diagnostics = diags,
                        challengeEvaluation = challengeEval,
                        simulationCount = current.simulationCount + 1L,
                    )
                }
            }
        }

        // Periodic heartbeat for 30-min stability soak monitoring (Log.e visible in PICO Emulator)
        scope.launch {
            while (isActive) {
                delay(10_000L)
                val up = (System.currentTimeMillis() - startTimeMs) / 1000L
                _uiState.update { it.copy(uptimeSeconds = up) }
                if (up > 0 && up % 60L == 0L) {
                    val cur = _uiState.value
                    val runtime = Runtime.getRuntime()
                    val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
                    Log.e(
                        TAG,
                        "HEARTBEAT uptime=${up}s sims=${cur.simulationCount} heapMB=$usedMb " +
                            "preset=${cur.params.preset.id} D0=${String.format(Locale.US, "%.1f", cur.result.metrics.directivityDbi)}dBi"
                    )
                }
            }
        }
    }

    fun selectPreset(preset: ArrayPreset) {
        stopAutoSweep()
        // Exit any active guided challenge if user explicitly switches away from its target topology
        _uiState.update { cur ->
            val activeIdx = cur.activeChallengeIndex
            val keepChallenge = activeIdx != null && challenges.getOrNull(activeIdx)?.initialParams?.preset == preset
            if (keepChallenge) cur else cur.copy(activeChallengeIndex = null, challengeEvaluation = null)
        }
        val next = _paramsFlow.value.copy(
            preset = preset,
            frequencyGhz = preset.defaultFreqGhz,
            spacingLambda = preset.defaultSpacingLambda,
            steerThetaDeg = if (preset == ArrayPreset.TWO_SOURCE_GRATING) 20f else if (preset.supportsSteering) 15f else 0f,
            steerPhiDeg = if (preset.supportsSteering) 20f else 0f,
            windowFunction = WindowFunction.UNIFORM,
            customElements = null,
            customName = null,
        )
        _paramsFlow.value = next
        setStatus("已切换预设：${preset.titleZh}")
        Log.e(TAG, "Preset selected: ${preset.id}")
    }

    fun updateParams(transform: (SimulationParams) -> SimulationParams) {
        val next = transform(_paramsFlow.value)
        _paramsFlow.value = next
    }

    fun applyDiagnosticFix(diag: RfDiagnostic) {
        val fix = diag.fixParams ?: return
        stopAutoSweep()
        val next = fix(_paramsFlow.value)
        _paramsFlow.value = next
        setStatus("已应用优化：${diag.actionLabelZh ?: diag.titleZh}")
        Log.e(TAG, "Applied diagnostic fix: ${diag.id}")
    }

    fun setRenderStyle(style: RenderStyle) {
        _paramsFlow.value = _paramsFlow.value.copy(renderStyle = style)
    }

    fun cycleRenderStyle() {
        val styles = RenderStyle.entries
        val cur = _paramsFlow.value.renderStyle
        val next = styles[(cur.ordinal + 1) % styles.size]
        setRenderStyle(next)
        setStatus("渲染模式：${next.titleZh}")
    }

    fun setScaleMode(mode: ScaleMode) {
        _paramsFlow.value = _paramsFlow.value.copy(scaleMode = mode)
    }

    fun toggleCutRings() {
        _uiState.update { it.copy(showCutRings = !it.showCutRings) }
    }

    fun toggleBeamVector() {
        _uiState.update { it.copy(showBeamVector = !it.showBeamVector) }
    }

    fun toggleFloatingBadge() {
        _uiState.update { it.copy(showFloatingBadge = !it.showFloatingBadge) }
    }

    fun setCameraPreset(preset: VolumeCameraPreset) {
        _uiState.update { cur ->
            cur.copy(
                cameraPreset = preset,
                cameraPresetRevision = cur.cameraPresetRevision + 1L,
                statusMessage = "3D 视角：${preset.titleZh}",
            )
        }
    }

    fun toggleAutoSweep() {
        if (_uiState.value.autoSweepEnabled) {
            stopAutoSweep()
        } else {
            startAutoSweep()
        }
    }

    fun startAutoSweep() {
        if (!_paramsFlow.value.preset.supportsSteering && _paramsFlow.value.customElements == null) {
            setStatus("当前天线为固定指向，切换至相控阵可启用电扫描")
            return
        }
        sweepJob?.cancel()
        _uiState.update { it.copy(autoSweepEnabled = true, statusMessage = "已开启相控阵自动波束扫描") }
        Log.e(TAG, "Auto-sweep started")
        sweepJob = scope.launch {
            while (isActive) {
                sweepPhaseRad += 0.12
                val theta = (36.0 * sin(sweepPhaseRad)).toFloat()
                val phi = (180.0 * cos(sweepPhaseRad * 0.45)).toFloat()
                _paramsFlow.value = _paramsFlow.value.copy(
                    steerThetaDeg = theta.coerceIn(-55f, 55f),
                    steerPhiDeg = phi.coerceIn(-180f, 180f),
                )
                delay(120L)
            }
        }
    }

    fun stopAutoSweep() {
        sweepJob?.cancel()
        sweepJob = null
        if (_uiState.value.autoSweepEnabled) {
            _uiState.update { it.copy(autoSweepEnabled = false) }
            Log.e(TAG, "Auto-sweep stopped")
        }
    }

    fun startChallenge(index: Int) {
        val ch = challenges.getOrNull(index) ?: return
        stopAutoSweep()
        _uiState.update { it.copy(activeChallengeIndex = index, statusMessage = "已载入挑战：${ch.titleZh}") }
        _paramsFlow.value = ch.initialParams
        Log.e(TAG, "Challenge started: ${ch.id}")
    }

    fun exitChallenge() {
        _uiState.update { it.copy(activeChallengeIndex = null, challengeEvaluation = null) }
    }

    fun importCustomJson(json: String): Boolean {
        stopAutoSweep()
        val parsed = RfAdvisorEngine.parseCustomArrayJson(json)
        return parsed.fold(
            onSuccess = { (name, elements) ->
                _paramsFlow.value = _paramsFlow.value.copy(
                    customElements = elements,
                    customName = name,
                    steerThetaDeg = 0f,
                    steerPhiDeg = 0f,
                )
                setStatus("已导入自定义阵列：$name (${elements.size} 振子)")
                Log.e(TAG, "Custom JSON array imported: $name (${elements.size} elements)")
                true
            },
            onFailure = { err ->
                setStatus("JSON 导入失败：${err.message}")
                Log.e(TAG, "Custom JSON import failed: ${err.message}")
                false
            }
        )
    }

    fun importSampleCustomArray(): Boolean = importCustomJson(RfAdvisorEngine.sampleCustomJson)

    fun exportCurrentJson(): String {
        val cur = _uiState.value
        val name = cur.params.customName ?: cur.params.preset.titleZh
        return RfAdvisorEngine.exportElementsToJson(name, cur.result.elements)
    }

    fun notifyStatus(msg: String) {
        setStatus(msg)
    }

    private fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }
}
