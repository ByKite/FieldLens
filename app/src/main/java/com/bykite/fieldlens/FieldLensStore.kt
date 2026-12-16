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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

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
    val showCutPlanes: Boolean = true,
    val showReferenceGhost: Boolean = true,
    val showPhaseColors: Boolean = true,
    val showFloatingBadge: Boolean = true,
    val cameraPreset: VolumeCameraPreset = VolumeCameraPreset.ISO,
    val cameraPresetRevision: Long = 0L,
    val activeChallengeIndex: Int? = null,
    val challengeEvaluation: ChallengeEvaluation? = null,
    val lessonInputNs: Long = 0,
    val lessonPlaying: Boolean = false,
    val sectionOpen: Boolean = false,
    val comparisonReading: SimulationResult? = null,
    val demoTourStep: Int? = null,
    val demoTourCaption: String? = null,
    val statusMessage: String? = null,
    val comparison: String? = null,
    val simulationCount: Long = 1L,
    val uptimeSeconds: Long = 0L,
) {
    val params get() = result.params
}

private const val TAG = "FieldLens"
val FieldLensStore by lazy { LabSession(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), startInLesson = true) }

/** UI events and publication run on one dispatcher. Only the solver runs off-thread. */
class LabSession internal constructor(
    private val scope: CoroutineScope,
    private val tourStepDelayMs: Long = 3_600L,
    startInLesson: Boolean = false,
    private val solve: (SimulationParams) -> SimulationResult = { RfPhysicsEngine.simulate(it) },
) {
    private data class Experiment(val params: SimulationParams, val challenge: Int? = null, val sweep: Boolean = false,
                                  val inputNs: Long = 0)

    private fun SimulationParams.sameField(other: SimulationParams) =
        this == other || renderStyle != other.renderStyle && copy(renderStyle = other.renderStyle) == other

    private val initialParams = SimulationParams(steerThetaDeg = 18f, steerPhiDeg = 25f)
    private val lessonParams = SimulationParams(spacingLambda = .90f, steerThetaDeg = 36f, steerPhiDeg = 20f,
        dynamicRangeDb = 24f, lesson = true)
    private val requested = MutableStateFlow(Experiment(if (startInLesson) lessonParams else initialParams))
    private val _uiState = MutableStateFlow(FieldLensUiState(solve(requested.value.params)))
    val uiState: StateFlow<FieldLensUiState> = _uiState.asStateFlow()

    val challenges: List<GuidedChallenge> get() = RfAdvisorEngine.challenges

    private var sweepJob: Job? = null
    private var tourJob: Job? = null
    private var sweepPhaseRad: Double = 0.0
    private val startTimeNs = System.nanoTime()

    // At most 41 uniform settings in this lesson. Keep exact results only until the user leaves.
    private val lessonFields = mutableMapOf<SimulationParams, SimulationResult>()

    init {
        if (startInLesson) lessonFields[lessonParams] = uiState.value.result
        scope.launch {
            requested.collect { request ->
                val before = uiState.value
                val p = request.params
                if (before.params == p && before.activeChallengeIndex == request.challenge) return@collect
                val renderOnly = before.params.sameField(p)
                val refBefore = before.reference
                val refTarget = refBefore?.params?.takeIf {
                    it.scaleMode != p.scaleMode || it.dynamicRangeDb != p.dynamicRangeDb
                }?.copy(scaleMode = p.scaleMode, dynamicRangeDb = p.dynamicRangeDb)
                if (!p.lesson) lessonFields.clear()
                val cached = if (renderOnly) before.result else refBefore?.takeIf { it.params.sameField(p) }
                    ?: if (p.lesson) lessonFields[p] else null
                val field = cached ?: withContext(Dispatchers.Default) { solve(p) }
                if (p.lesson && cached == null && p.spacingLambda in .50f.. .90f) {
                    val tick = (p.spacingLambda * 100).roundToInt()
                    if (p == lessonParams.copy(spacingLambda = tick / 100f)) lessonFields[p] = field
                }
                val resyncedRef = when {
                    refTarget == null -> null
                    refTarget.sameField(p) -> field
                    else -> withContext(Dispatchers.Default) { solve(refTarget) }
                }
                // A material change during a solve can use that field; a new angle cannot.
                val latest = requested.value
                if (!p.sameField(latest.params)) return@collect
                if (BuildConfig.DEBUG && latest.inputNs > 0) {
                    Log.e("FieldLensTiming", "state ${latest.inputNs} ${System.nanoTime()} ${p.spacingLambda}")
                }
                val result = if (field.params == latest.params) field else field.copy(params = latest.params)
                val current = uiState.value
                val nextRef = if (resyncedRef != null && current.reference === refBefore) {
                    if (refTarget?.sameField(latest.params) == true) result else resyncedRef
                } else current.reference
                _uiState.value = current.copy(
                    result = result,
                    lessonInputNs = latest.inputNs,
                    reference = nextRef,
                    comparisonReading = when {
                        !result.params.lesson -> null
                        result.params.spacingLambda == .67f && result.params.windowFunction == WindowFunction.UNIFORM -> result
                        else -> current.comparisonReading
                    },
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
        stopDemoTour()
        stopAutoSweep()
        val current = requested.value.params
        val next = if (preset == initialParams.preset) {
            initialParams.copy(
                scaleMode = current.scaleMode,
                renderStyle = current.renderStyle,
                dynamicRangeDb = current.dynamicRangeDb,
            )
        } else current.copy(
            preset = preset,
            lesson = false,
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
        stopDemoTour()
        stopAutoSweep()
        requested.update { it.copy(params = transform(it.params), inputNs = if (it.params.lesson) System.nanoTime() else 0) }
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
        stopDemoTour()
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
        stopDemoTour()
        requested.update { it.copy(params = it.params.copy(scaleMode = mode)) }
    }

    fun setDynamicRangeDb(db: Float) {
        if (!db.isFinite()) return
        stopDemoTour()
        val clamped = db.coerceIn(15f, 45f)
        requested.update { it.copy(params = it.params.copy(dynamicRangeDb = clamped)) }
    }

    fun toggleReference() {
        stopDemoTour()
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
        updateParams {
            reference.params.copy(
                renderStyle = it.renderStyle,
                scaleMode = it.scaleMode,
                dynamicRangeDb = it.dynamicRangeDb,
            )
        }
    }

    fun toggleCutRings() {
        _uiState.update { it.copy(showCutRings = !it.showCutRings) }
    }

    fun toggleCutPlanes() {
        _uiState.update { it.copy(showCutPlanes = !it.showCutPlanes) }
    }

    fun toggleReferenceGhost() {
        _uiState.update { it.copy(showReferenceGhost = !it.showReferenceGhost) }
    }

    fun togglePhaseColors() {
        _uiState.update { it.copy(showPhaseColors = !it.showPhaseColors) }
    }

    fun toggleFloatingBadge() {
        _uiState.update { it.copy(showFloatingBadge = !it.showFloatingBadge) }
    }

    fun setCameraPreset(preset: VolumeCameraPreset) {
        stopDemoTour()
        _uiState.update { cur ->
            cur.copy(
                cameraPreset = preset,
                cameraPresetRevision = cur.cameraPresetRevision + 1L,
                statusMessage = "3D 视角：${preset.titleZh}",
            )
        }
    }

    private var savedWorkbench: FieldLensUiState? = null

    fun switchLab() {
        stopDemoTour()
        stopAutoSweep()
        val shown = uiState.value
        if (shown.params.lesson) {
            val saved = savedWorkbench
            requested.value = Experiment(saved?.params ?: initialParams, saved?.activeChallengeIndex)
            if (saved != null) {
                _uiState.value = saved.copy(cameraPresetRevision = shown.cameraPresetRevision + 1,
                    simulationCount = shown.simulationCount, uptimeSeconds = shown.uptimeSeconds)
            } else {
                _uiState.update { it.copy(sectionOpen = false, comparisonReading = null, cameraPreset = VolumeCameraPreset.ISO,
                    cameraPresetRevision = it.cameraPresetRevision + 1) }
            }
            savedWorkbench = null
        } else {
            savedWorkbench = shown
            requested.value = Experiment(lessonParams)
            _uiState.update { it.copy(reference = null, sectionOpen = false, comparisonReading = null,
                cameraPreset = VolumeCameraPreset.ISO, cameraPresetRevision = it.cameraPresetRevision + 1) }
        }
    }

    fun setLessonSpacing(d: Float) {
        if (!requested.value.params.lesson || !d.isFinite()) return
        updateParams { it.copy(spacingLambda = (d * 100).roundToInt().coerceIn(50, 90) / 100f) }
    }

    fun releaseGrip(d: Float) {
        setLessonSpacing(when {
            kotlin.math.abs(d - .50f) <= .025f -> .50f
            kotlin.math.abs(d - .67f) <= .025f -> .67f
            kotlin.math.abs(d - .90f) <= .025f -> .90f
            else -> d
        })
    }

    fun tapGrip() {
        val p = requested.value.params
        if (!p.lesson) return
        when {
            p.spacingLambda > .67f -> setLessonSpacing(.67f)
            p.spacingLambda == .67f && !uiState.value.sectionOpen -> toggleSection()
            p.spacingLambda > .50f -> setLessonSpacing(.50f)
            else -> {
                _uiState.update { it.copy(sectionOpen = false, comparisonReading = null) }
                updateParams { lessonParams }
            }
        }
    }

    fun toggleLessonWindow() {
        if (!requested.value.params.lesson) return
        updateParams { p -> p.copy(windowFunction = if (p.windowFunction == WindowFunction.UNIFORM)
            WindowFunction.CHEBYSHEV else WindowFunction.UNIFORM) }
    }

    fun toggleSection() {
        stopDemoTour()
        _uiState.update { it.copy(sectionOpen = !it.sectionOpen) }
    }

    fun toggleLessonTour() {
        if (!requested.value.params.lesson) return
        if (uiState.value.lessonPlaying) return stopDemoTour()
        stopDemoTour()
        _uiState.update { it.copy(lessonPlaying = true, sectionOpen = false, comparisonReading = null,
            cameraPreset = VolumeCameraPreset.ISO, cameraPresetRevision = it.cameraPresetRevision + 1) }
        tourJob = scope.launch {
            suspend fun show(percent: Int) {
                val p = lessonParams.copy(spacingLambda = percent / 100f)
                requested.value = Experiment(p, inputNs = System.nanoTime())
                uiState.first { it.params == p }
            }
            show(90)
            delay(tourStepDelayMs * 3 / 10)
            for (i in 89 downTo 67) {
                show(i)
                delay(tourStepDelayMs / 95)
            }
            delay(tourStepDelayMs * 3 / 8)
            _uiState.update { it.copy(sectionOpen = true) }
            delay(tourStepDelayMs / 2)
            for (i in 66 downTo 50) {
                show(i)
                delay(tourStepDelayMs / 95)
            }
            _uiState.update { it.copy(lessonPlaying = false) }
            tourJob = null
        }
    }

    fun toggleDemoTour() {
        if (_uiState.value.demoTourStep != null) stopDemoTour() else startDemoTour()
    }

    fun startDemoTour() {
        stopAutoSweep()
        tourJob?.cancel()
        Log.e(TAG, "Guided 4-act demo tour started")
        tourJob = scope.launch {
            val base = initialParams.copy(
                scaleMode = ScaleMode.LOG_DB,
                renderStyle = requested.value.params.renderStyle,
                dynamicRangeDb = requested.value.params.dynamicRangeDb,
            )
            // Act 1: 4x4 0.50λ Uniform at 18°/25°, lock Reference A with 3D E/H cut ribbons & phase wave
            _uiState.update {
                it.copy(
                    reference = null,
                    comparison = null,
                    showCutPlanes = true,
                    showReferenceGhost = true,
                    showPhaseColors = true,
                    demoTourStep = 1,
                    demoTourCaption = "演示 1/4 · 锁定基准 A：4×4 均匀相控阵 (0.50λ)，青色与琥珀色标出两条正交剖面",
                    statusMessage = "自动演示 1/4：锁定参考 A",
                )
            }
            requested.value = Experiment(base, challenge = null)
            val step1 = uiState.first { it.params.sameField(base) && it.activeChallengeIndex == null }
            _uiState.update { it.copy(reference = step1.result) }
            delay(tourStepDelayMs)

            // Act 2: Widen spacing to 1.20λ -> off-plane grating lobes erupt outside E/H cut ribbons
            val gratingParams = base.copy(spacingLambda = 1.20f, renderStyle = requested.value.params.renderStyle)
            _uiState.update {
                it.copy(
                    demoTourStep = 2,
                    demoTourCaption = "演示 2/4 · 栅瓣爆发 (1.20λ)：转动模型，找出两条剖面之外的强峰",
                    statusMessage = "自动演示 2/4：观察离面栅瓣",
                )
            }
            requested.value = Experiment(gratingParams, challenge = null)
            uiState.first { it.params.sameField(gratingParams) }
            delay(tourStepDelayMs)

            // Act 3: Converge spacing back to 0.50λ -> grating lobes vanish cleanly
            val fixedParams = base.copy(spacingLambda = 0.50f, renderStyle = requested.value.params.renderStyle)
            _uiState.update {
                it.copy(
                    demoTourStep = 3,
                    demoTourCaption = "演示 3/4 · 消除栅瓣 (0.50λ)：观察相同方向上还剩多少响应",
                    statusMessage = "自动演示 3/4：收敛间距消栅瓣",
                )
            }
            requested.value = Experiment(fixedParams, challenge = null)
            uiState.first { it.params.sameField(fixedParams) }
            delay(tourStepDelayMs)

            // Act 4: Switch to Dolph-Chebyshev -> 3D Reference A ghost reveals sidelobe drop & main-lobe broadening
            val chebParams = fixedParams.copy(windowFunction = WindowFunction.CHEBYSHEV, renderStyle = requested.value.params.renderStyle)
            _uiState.update {
                it.copy(
                    demoTourStep = 4,
                    demoTourCaption = "演示 4/4 · 切比雪夫加权：对照参考轮廓，观察次峰降低与主束展宽",
                    statusMessage = "自动演示 4/4：3D 残影对照压旁瓣",
                )
            }
            requested.value = Experiment(chebParams, challenge = null)
            uiState.first { it.params.sameField(chebParams) }
            delay(tourStepDelayMs)

            _uiState.update {
                it.copy(
                    demoTourStep = null,
                    demoTourCaption = null,
                    statusMessage = "自动演示完成：可拖动 3D 辐射场继续观察 A/B 残影对照",
                )
            }
            tourJob = null
            Log.e(TAG, "Guided 4-act demo tour completed")
        }
    }

    fun stopDemoTour() {
        val active = tourJob != null || _uiState.value.demoTourStep != null || _uiState.value.lessonPlaying
        tourJob?.cancel()
        tourJob = null
        if (active) {
            _uiState.update { it.copy(lessonPlaying = false, demoTourStep = null, demoTourCaption = null, statusMessage = "自动演示已停止") }
            Log.e(TAG, "Guided demo tour stopped")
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
        stopDemoTour()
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
        stopDemoTour()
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
                stopDemoTour()
                stopAutoSweep()
                _uiState.update { it.copy(reference = null, comparison = null) }
                val current = requested.value.params
                requested.value = Experiment(SimulationParams(
                    customElements = elements,
                    customName = name,
                    scaleMode = current.scaleMode,
                    renderStyle = current.renderStyle,
                    dynamicRangeDb = current.dynamicRangeDb,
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
