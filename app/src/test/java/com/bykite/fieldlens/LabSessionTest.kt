package com.bykite.fieldlens

import com.bykite.fieldlens.rfengine.ArrayPreset
import com.bykite.fieldlens.rfengine.RenderStyle
import com.bykite.fieldlens.rfengine.RfPhysicsEngine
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
}
