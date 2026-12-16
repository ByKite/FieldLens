package com.bykite.fieldlens

import com.bykite.fieldlens.rfengine.ArrayPreset
import com.bykite.fieldlens.rfengine.RenderStyle
import com.bykite.fieldlens.rfengine.RfPhysicsEngine
import com.bykite.fieldlens.rfengine.ScaleMode
import com.bykite.fieldlens.rfengine.WindowFunction
import com.bykite.fieldlens.spatial.sameElementLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LabSessionTest {
    private fun sessionTest(test: suspend CoroutineScope.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job(coroutineContext[Job]))
        try {
            withTimeout(5000) { scope.test() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun lessonRequiresCheckingTheSectorAndLeavesWorkbenchIntact() = sessionTest {
        val session = LabSession(this, startInLesson = true)
        val state = session.uiState
        val start = state.value
        fun boardWidth(s: FieldLensUiState) = com.bykite.fieldlens.spatial.ArrayFootprint(s.result.elements, true).width - .036f
        assertNotNull(start.result.lesson)
        session.setLessonSpacing(.67f)
        val trap = state.first { it.params.spacingLambda == .67f }
        assertFalse(trap.result.lesson!!.passed)
        session.toggleSection()
        assertTrue(state.value.sectionOpen)
        session.setLessonSpacing(.50f)
        val done = state.first { it.params.spacingLambda == .50f }
        assertTrue(done.result.lesson!!.passed)
        assertEquals(.50f / .90f, boardWidth(done) / boardWidth(start), .001f)
        session.switchLab()
        state.first { !it.params.lesson }
        session.selectPreset(ArrayPreset.PA_8X8_28G)
        val old = state.first { it.params.preset == ArrayPreset.PA_8X8_28G }
        session.switchLab()
        state.first { it.params.lesson }
        session.switchLab()
        assertEquals(old.params, state.first { !it.params.lesson }.params)
    }

    @Test fun gripReleaseSnapsDespiteEndpointReboundWithoutChangingSliderPrecision() = sessionTest {
        val session = LabSession(this, startInLesson = true)
        val state = session.uiState
        for ((release, target) in listOf(.52f to .50f, .535f to .54f, .689f to .67f, .88f to .90f)) {
            session.releaseGrip(release)
            state.first { it.params.spacingLambda == target }
        }
        session.setLessonSpacing(.52f)
        state.first { it.params.spacingLambda == .52f }
    }

    @Test fun lessonReusesExactSpacingButNotDifferentWeightsOrWorkbench() = sessionTest {
        val session = LabSession(this, startInLesson = true)
        val state = session.uiState
        val first = state.value.result.mesh
        session.setLessonSpacing(.67f)
        val mid = state.first { it.params.spacingLambda == .67f }
        session.setLessonSpacing(.90f)
        assertSame(first, state.first { it.params.spacingLambda == .90f }.result.mesh)
        session.setLessonSpacing(.67f)
        val repeat = state.first { it.params.spacingLambda == .67f }
        assertSame(mid.result.mesh, repeat.result.mesh)
        assertEquals(mid.simulationCount, repeat.simulationCount)
        session.toggleLessonWindow()
        assertNotSame(mid.result.mesh, state.first { it.params.windowFunction == WindowFunction.CHEBYSHEV }.result.mesh)
        session.switchLab()
        state.first { !it.params.lesson }
        session.switchLab()
        assertNotSame(first, state.first { it.params.lesson }.result.mesh)
    }

    @Test fun gripStepsThroughMeasurementSectionAndReset() = sessionTest {
        val session = LabSession(this, startInLesson = true)
        val state = session.uiState
        session.tapGrip()
        assertFalse(state.first { it.params.spacingLambda == .67f }.sectionOpen)
        session.tapGrip()
        assertTrue(state.value.sectionOpen)
        session.tapGrip()
        assertTrue(state.first { it.params.spacingLambda == .50f }.result.lesson!!.passed)
        session.tapGrip()
        val reset = state.first { it.params.spacingLambda == .90f }
        assertFalse(reset.sectionOpen)
        assertNull(reset.comparisonReading)
        session.switchLab()
        val lab = state.first { !it.params.lesson }
        session.tapGrip()
        assertEquals(lab, state.value)
    }

    @Test
    fun lessonTourStopsAndTaperHasACost() = sessionTest {
        val session = LabSession(this, tourStepDelayMs = 20, startInLesson = true)
        val state = session.uiState
        session.toggleLessonTour()
        state.first { it.lessonPlaying }
        session.setLessonSpacing(.50f)
        assertFalse(state.value.lessonPlaying)
        session.toggleLessonWindow()
        val weighted = state.first { it.params.windowFunction == WindowFunction.CHEBYSHEV }
        assertFalse(weighted.result.lesson!!.passed)
        session.toggleLessonTour()
        val final = state.first { !it.lessonPlaying && it.result.lesson?.passed == true }
        assertTrue(final.sectionOpen)
        assertEquals(.67f, final.comparisonReading!!.params.spacingLambda, .001f)
    }

    @Test
    fun materialReusesFieldAndPinnedReferenceSurvivesTaperAndRestore() = sessionTest {
        val session = LabSession(this)
        val state = session.uiState
        val original = state.value.result
        session.toggleReference()
        session.setRenderStyle(RenderStyle.WIREFRAME)
        val styled = state.first { it.params.renderStyle == RenderStyle.WIREFRAME }
        assertSame(original.mesh, styled.result.mesh)
        assertEquals(1L, styled.simulationCount)
        session.updateParams { it.copy(windowFunction = WindowFunction.CHEBYSHEV) }
        val weighted = state.first { it.params.windowFunction == WindowFunction.CHEBYSHEV }
        assertSame(original, weighted.reference)
        assertFalse(sameElementLayout(original.elements, weighted.result.elements))
        session.restoreReference()
        val restored = state.first { it.params.windowFunction == WindowFunction.UNIFORM }
        assertEquals(original.metrics, restored.result.metrics)
        assertSame(original.mesh, restored.result.mesh)
        assertEquals(weighted.simulationCount, restored.simulationCount)
        assertEquals(RenderStyle.WIREFRAME, restored.params.renderStyle)
        session.selectPreset(ArrayPreset.PA_8X8_28G)
        assertNull(state.first { it.params.preset == ArrayPreset.PA_8X8_28G }.reference)
    }

    @Test
    fun staleSolveCannotOverwriteNewInput() = sessionTest {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val session = LabSession(this) { params ->
            if (params.steerThetaDeg == 20f) {
                started.complete(Unit)
                check(release.await(3, TimeUnit.SECONDS))
            }
            RfPhysicsEngine.simulate(params)
        }
        val original = session.uiState.value.result
        session.updateParams { it.copy(steerThetaDeg = 20f) }
        started.await()
        session.updateParams { it.copy(steerThetaDeg = 40f) }
        release.countDown()
        val final = session.uiState.first { it.params.steerThetaDeg == 40f }
        assertEquals(2L, final.simulationCount)
        assertTrue(sameElementLayout(original.elements, final.result.elements))
    }

    @Test
    fun manualEditDuringSweepKeepsLastVisibleAnglesAndPendingStyle() = sessionTest {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val session = LabSession(this) { params ->
            if (params.steerThetaDeg != 18f) {
                started.complete(Unit)
                check(release.await(3, TimeUnit.SECONDS))
            }
            RfPhysicsEngine.simulate(params)
        }
        session.startAutoSweep()
        started.await()
        session.setRenderStyle(RenderStyle.WIREFRAME)
        session.updateParams { it.copy(spacingLambda = 1.20f) }
        release.countDown()
        val final = session.uiState.first { it.params.spacingLambda == 1.20f }
        assertFalse(final.autoSweepEnabled)
        assertEquals(18f, final.params.steerThetaDeg, 0f)
        assertEquals(25f, final.params.steerPhiDeg, 0f)
        assertEquals(RenderStyle.WIREFRAME, final.params.renderStyle)
        assertTrue(final.result.metrics.hasGratingLobe)
        assertEquals(2L, final.simulationCount)
    }

    @Test
    fun restartingChallengeWithSameParamsGradesWithoutResimulating() = sessionTest {
        val session = LabSession(this)
        val state = session.uiState
        session.startChallenge(0)
        val initial = state.first { it.activeChallengeIndex == 0 }
        session.exitChallenge()
        assertNull(state.first { it.activeChallengeIndex == null }.challengeEvaluation)
        session.startChallenge(0)
        val restarted = state.first { it.activeChallengeIndex == 0 }
        assertNotNull(restarted.challengeEvaluation)
        assertEquals(initial.challengeEvaluation, restarted.challengeEvaluation)
        assertSame(initial.result.mesh, restarted.result.mesh)
        assertFalse(session.importCustomJson("invalid"))
        assertEquals(0, state.value.activeChallengeIndex)
        assertTrue(session.importSampleCustomArray())
        val custom = state.first { it.params.customElements != null }
        assertNull(custom.activeChallengeIndex)
        assertNull(custom.challengeEvaluation)
    }

    @Test
    fun demoTourRunsFourActsAndLeavesReferenceComparisonActive() = sessionTest {
        val session = LabSession(this, tourStepDelayMs = 20L)
        val state = session.uiState
        session.startDemoTour()
        val act2 = state.first { it.demoTourStep == 2 && it.result.metrics.hasGratingLobe }
        assertNotNull(act2.reference)
        assertEquals(1.20f, act2.params.spacingLambda, 0.001f)
        val finished = state.first { it.demoTourStep == null && it.params.windowFunction == WindowFunction.CHEBYSHEV }
        assertNull(finished.demoTourCaption)
        assertNotNull(finished.reference)
        assertFalse(finished.result.metrics.hasGratingLobe)
        assertTrue(finished.result.metrics.peakSidelobeDb < finished.reference!!.metrics.peakSidelobeDb - 5f)
    }

    @Test
    fun manualEditCancelsDemoTourImmediately() = sessionTest {
        val session = LabSession(this, tourStepDelayMs = 2_000L)
        val state = session.uiState
        session.startDemoTour()
        state.first { it.demoTourStep == 1 && it.reference != null }
        session.updateParams { it.copy(steerThetaDeg = 32f) }
        val manual = state.first { it.params.steerThetaDeg == 32f }
        assertNull(manual.demoTourStep)
        assertNull(manual.demoTourCaption)
    }

    @Test
    fun overlayTogglesDynamicRangeAndPhaseAwareLayoutComparisonWork() = sessionTest {
        val session = LabSession(this)
        val state = session.uiState
        val before = state.value.result
        assertTrue(state.value.showCutPlanes)
        assertTrue(state.value.showReferenceGhost)
        assertTrue(state.value.showPhaseColors)
        session.toggleCutPlanes()
        session.toggleReferenceGhost()
        session.togglePhaseColors()
        assertFalse(state.value.showCutPlanes)
        assertFalse(state.value.showReferenceGhost)
        assertFalse(state.value.showPhaseColors)
        session.setDynamicRangeDb(40f)
        val zoomed = state.first { it.params.dynamicRangeDb == 40f }
        assertEquals(40f, zoomed.params.dynamicRangeDb, 0f)
        session.setDynamicRangeDb(99f)
        assertEquals(45f, state.first { it.params.dynamicRangeDb == 45f }.params.dynamicRangeDb, 0f)
        session.updateParams { it.copy(steerThetaDeg = 35f) }
        val steered = state.first { it.params.steerThetaDeg == 35f }
        assertTrue(sameElementLayout(before.elements, steered.result.elements, checkPhase = false))
        assertFalse(sameElementLayout(before.elements, steered.result.elements, checkPhase = true))
    }

    @Test
    fun scaleOrDynamicRangeChangeCancelsDemoTourAndIgnoresNonFiniteDb() = sessionTest {
        val session = LabSession(this, tourStepDelayMs = 2_000L)
        val state = session.uiState
        session.startDemoTour()
        state.first { it.demoTourStep == 1 && it.reference != null }
        session.setScaleMode(ScaleMode.LINEAR_POWER)
        val linear = state.first { it.params.scaleMode == ScaleMode.LINEAR_POWER }
        assertNull(linear.demoTourStep)
        assertNull(linear.demoTourCaption)
        session.startDemoTour()
        state.first { it.demoTourStep == 1 && it.reference != null }
        session.setDynamicRangeDb(40f)
        val zoomed = state.first { it.params.dynamicRangeDb == 40f }
        assertNull(zoomed.demoTourStep)
        assertNull(zoomed.demoTourCaption)
        session.setDynamicRangeDb(Float.NaN)
        session.setDynamicRangeDb(Float.POSITIVE_INFINITY)
        assertEquals(40f, state.value.params.dynamicRangeDb, 0f)
    }

    @Test
    fun pinnedReferenceResyncs3dScaleWhenScaleModeOrDynamicRangeChanges() = sessionTest {
        val session = LabSession(this)
        val state = session.uiState
        session.toggleReference()
        assertNotNull(state.value.reference)
        // Changing scale while A == B keeps reference.mesh === result.mesh (no false ghost).
        session.setDynamicRangeDb(40f)
        val sameAt40 = state.first { it.params.dynamicRangeDb == 40f }
        assertNotNull(sameAt40.reference)
        assertSame(sameAt40.result.mesh, sameAt40.reference!!.mesh)
        assertEquals(40f, sameAt40.reference!!.params.dynamicRangeDb, 0f)
        // Diverge B from A, then switch to linear scale: reference must re-solve in LINEAR_POWER too.
        session.updateParams { it.copy(windowFunction = WindowFunction.CHEBYSHEV) }
        state.first { it.params.windowFunction == WindowFunction.CHEBYSHEV }
        session.setScaleMode(ScaleMode.LINEAR_POWER)
        val divergedLinear = state.first { it.params.scaleMode == ScaleMode.LINEAR_POWER }
        val ref = divergedLinear.reference
        assertNotNull(ref)
        assertNotSame(divergedLinear.result.mesh, ref!!.mesh)
        assertEquals(ScaleMode.LINEAR_POWER, ref.params.scaleMode)
        assertEquals(WindowFunction.UNIFORM, ref.params.windowFunction)
        assertEquals(40f, ref.params.dynamicRangeDb, 0f)
        // Restoring A preserves LINEAR_POWER + 40 dB and reuses the synced reference mesh.
        session.restoreReference()
        val restored = state.first { it.params.windowFunction == WindowFunction.UNIFORM }
        assertSame(ref.mesh, restored.result.mesh)
        assertEquals(ScaleMode.LINEAR_POWER, restored.params.scaleMode)
    }
}
