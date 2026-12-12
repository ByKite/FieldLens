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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

enum class VolumeCameraPreset(val titleZh: String, val pitchDeg: Float, val yawDeg: Float) {
    ISO("立体视角", 26f, 16f),
    FRONT("正视", 0f, 0f),
    SIDE("侧视", 0f, 90f),
    TOP_DOWN("俯视", 90f, 0f),
}

data class FieldLensUiState(
    val result: SimulationResult,
    val diagnostics: List<RfDiagnostic> = RfAdvisorEngine.diagnose(result),
    val reference: SimulationResult? = null,
    val autoSweepEnabled: Boolean = false,
    val showCutRings: Boolean = true,
    val showFloatingBadge: Boolean = true,
    val cameraPreset: VolumeCameraPreset = VolumeCameraPreset.ISO,
    val cameraPresetRevision: Long = 0L,
    val activeChallengeIndex: Int? = null,
    val challengeEvaluation: ChallengeEvaluation? = null,
    val statusMessage: String? = null,
    val comparison: String? = null,
    val simulationCount: Long = 1L,
    val uptimeSeconds: Long = 0L,
) {
    val params get() = result.params
}

private const val TAG = "FieldLens"
val FieldLensStore by lazy { LabSession(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }

/** UI events and publication run on one dispatcher. Only the solver runs off-thread. */
class LabSession internal constructor(
    private val scope: CoroutineScope,
    private val solve: (SimulationParams) -> SimulationResult = { RfPhysicsEngine.simulate(it) },
) {
    private data class Experiment(val params: SimulationParams, val challenge: Int? = null, val sweep: Boolean = false)

    private fun SimulationParams.sameField(other: SimulationParams) =
        this == other || renderStyle != other.renderStyle && copy(renderStyle = other.renderStyle) == other

    private val initialParams = SimulationParams(steerThetaDeg = 18f, steerPhiDeg = 25f)
    private val requested = MutableStateFlow(Experiment(initialParams))
    private val _uiState = MutableStateFlow(FieldLensUiState(solve(initialParams)))
    val uiState: StateFlow<FieldLensUiState> = _uiState.asStateFlow()

    val challenges: List<GuidedChallenge> get() = RfAdvisorEngine.challenges

    private var sweepJob: Job? = null
    private var sweepPhaseRad: Double = 0.0
    private val startTimeNs = System.nanoTime()

    init {
        scope.launch {
            requested.collect { request ->
                val before = uiState.value
                val p = request.params
                if (before.params == p && before.activeChallengeIndex == request.challenge) return@collect
                val renderOnly = before.params.sameField(p)
                val cached = if (renderOnly) before.result else before.reference?.takeIf { it.params.sameField(p) }
                val field = cached ?: withContext(Dispatchers.Default) { solve(p) }
                // A material change during a solve can use that field; a new angle cannot.
                val latest = requested.value
                if (!p.sameField(latest.params)) return@collect
                val result = if (field.params == latest.params) field else field.copy(params = latest.params)
                val current = uiState.value
                _uiState.value = current.copy(
                    result = result,
                    diagnostics = if (renderOnly) current.diagnostics else RfAdvisorEngine.diagnose(result),
                    comparison = when {
                        current.autoSweepEnabled || latest.challenge != current.activeChallengeIndex -> null
                        renderOnly -> current.comparison
                        else -> RfAdvisorEngine.compare(current.result, result)
                    },
                    activeChallengeIndex = latest.challenge,
                    challengeEvaluation = latest.challenge?.let { challenges[it].evaluate(result) },
                    simulationCount = current.simulationCount + if (cached == null) 1 else 0,
                )
            }
        }

        // Periodic heartbeat for 30-min stability soak monitoring (Log.e visible in PICO Emulator)
        scope.launch {
            var lastMinute = 0L
            while (isActive) {
                delay(10_000L)
                val up = (System.nanoTime() - startTimeNs) / 1_000_000_000L
                _uiState.update { it.copy(uptimeSeconds = up) }
                if (up / 60L > lastMinute) {
                    lastMinute = up / 60L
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
        val current = requested.value.params
        val next = if (preset == initialParams.preset) {
            initialParams.copy(scaleMode = current.scaleMode, renderStyle = current.renderStyle)
        } else current.copy(
            preset = preset,
            frequencyGhz = preset.defaultFreqGhz,
            spacingLambda = preset.defaultSpacingLambda,
            steerThetaDeg = if (preset == ArrayPreset.TWO_SOURCE_GRATING) 20f else if (preset.supportsSteering) 15f else 0f,
            steerPhiDeg = if (preset.supportsSteering) 20f else 0f,
            windowFunction = WindowFunction.UNIFORM,
            customElements = null,
            customName = null,
        )
        val keep = requested.value.challenge?.takeIf { challenges[it].initialParams.preset == preset }
        requested.value = Experiment(next, keep)
        _uiState.update { it.copy(reference = null, comparison = null) }
        setStatus("已切换预设：${preset.titleZh}")
        Log.e(TAG, "Preset selected: ${preset.id}")
    }

    fun updateParams(transform: (SimulationParams) -> SimulationParams) {
        stopAutoSweep()
        requested.update { it.copy(params = transform(it.params)) }
    }

    fun applyDiagnosticFix(diag: RfDiagnostic) {
        val fix = diag.fixParams ?: return
        if (diag !in uiState.value.diagnostics) return
        if (!uiState.value.autoSweepEnabled && requested.value.params != uiState.value.params) return
        updateParams(fix)
        setStatus("已应用优化：${diag.actionLabelZh ?: diag.titleZh}")
        Log.e(TAG, "Applied diagnostic fix: ${diag.id}")
    }

    fun setRenderStyle(style: RenderStyle) {
        requested.update { it.copy(params = it.params.copy(renderStyle = style)) }
    }

    fun cycleRenderStyle() {
        val styles = RenderStyle.entries
        val cur = requested.value.params.renderStyle
        val next = styles[(cur.ordinal + 1) % styles.size]
        setRenderStyle(next)
        setStatus("渲染模式：${next.titleZh}")
    }

    fun setScaleMode(mode: ScaleMode) {
        requested.update { it.copy(params = it.params.copy(scaleMode = mode)) }
    }

    fun toggleReference() {
        if (uiState.value.reference != null) {
            _uiState.update { it.copy(reference = null) }
            return
        }
        stopAutoSweep()
        val displayed = uiState.value
        if (requested.value != Experiment(displayed.params, displayed.activeChallengeIndex)) return
        _uiState.update { it.copy(reference = displayed.result) }
    }

    fun restoreReference() {
        val reference = uiState.value.reference ?: return
        updateParams { reference.params.copy(renderStyle = it.renderStyle) }
    }

    fun toggleCutRings() {
        _uiState.update { it.copy(showCutRings = !it.showCutRings) }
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
        val params = requested.value.params
        if (!params.preset.supportsSteering && params.customElements == null) {
            setStatus("当前天线为固定指向，切换至相控阵可启用电扫描")
            return
        }
        sweepJob?.cancel()
        _uiState.update { it.copy(autoSweepEnabled = true, comparison = null, statusMessage = "已开启相控阵自动波束扫描") }
        Log.e(TAG, "Auto-sweep started")
        sweepJob = scope.launch {
            while (isActive) {
                sweepPhaseRad += 0.12
                val theta = (36.0 * sin(sweepPhaseRad)).toFloat()
                val phi = (180.0 * cos(sweepPhaseRad * 0.45)).toFloat()
                // A slow device must finish its last scan before accepting the next tick.
                if (requested.value.params == uiState.value.params) {
                    requested.update { it.copy(params = it.params.copy(steerThetaDeg = theta, steerPhiDeg = phi), sweep = true) }
                }
                delay(120L)
            }
        }
    }

    fun stopAutoSweep() {
        sweepJob?.cancel()
        sweepJob = null
        if (_uiState.value.autoSweepEnabled) {
            // Drop only an unpublished sweep angle, keeping explicit style, scale and challenge edits.
            val shown = uiState.value.params
            requested.update {
                if (!it.sweep) it else it.copy(
                    params = it.params.copy(steerThetaDeg = shown.steerThetaDeg, steerPhiDeg = shown.steerPhiDeg),
                    sweep = false,
                )
            }
            _uiState.update { it.copy(autoSweepEnabled = false, statusMessage = "自动扫描已停止") }
            Log.e(TAG, "Auto-sweep stopped")
        }
    }

    fun startChallenge(index: Int) {
        val ch = challenges.getOrNull(index) ?: return
        stopAutoSweep()
        _uiState.update { it.copy(reference = null, comparison = null, statusMessage = "已载入挑战：${ch.titleZh}") }
        requested.value = Experiment(ch.initialParams, index)
        Log.e(TAG, "Challenge started: ${ch.id}")
    }

    fun exitChallenge() {
        requested.update { it.copy(challenge = null) }
        setStatus("已退出挑战")
    }

    fun importCustomJson(json: String): Boolean {
        val parsed = RfAdvisorEngine.parseCustomArrayJson(json)
        return parsed.fold(
            onSuccess = { (name, elements) ->
                stopAutoSweep()
                _uiState.update { it.copy(reference = null, comparison = null) }
                val current = requested.value.params
                requested.value = Experiment(SimulationParams(
                    customElements = elements,
                    customName = name,
                    scaleMode = current.scaleMode,
                    renderStyle = current.renderStyle,
                ))
                setStatus("已导入自定义阵列：$name (${elements.size} 振子)")
                Log.e(TAG, "Custom JSON array imported (${elements.size} elements)")
                true
            },
            onFailure = { err ->
                val reason = if (err is IllegalArgumentException) err.message else "请检查 JSON 结构与字段格式"
                setStatus("JSON 导入失败：$reason")
                false
            }
        )
    }

    fun importSampleCustomArray(): Boolean = importCustomJson(RfAdvisorEngine.sampleCustomJson)

    private fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }
}
