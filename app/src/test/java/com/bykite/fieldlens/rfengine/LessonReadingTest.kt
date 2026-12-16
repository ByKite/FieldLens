package com.bykite.fieldlens.rfengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.roundToInt

class LessonReadingTest {
    private val lesson = SimulationParams(steerThetaDeg = 36f, steerPhiDeg = 20f, lesson = true)

    @Test
    fun lessonRequiresExplicitOptInAndTheFixedExperiment() {
        val legacy = SimulationParams::class.java.constructors.single { it.parameterCount == 11 }
        val params = legacy.newInstance(lesson.preset, 5.8f, 0.5f, 36f, 20f, lesson.windowFunction,
            lesson.scaleMode, lesson.renderStyle, 30f, null, null) as SimulationParams
        assertFalse(params.lesson)
        for (p in listOf(params, lesson.copy(steerThetaDeg = 35f), lesson.copy(steerPhiDeg = 21f),
            lesson.copy(preset = ArrayPreset.PA_8X8_28G),
            lesson.copy(customElements = RfPhysicsEngine.buildElements(lesson)))) {
            assertNull(RfPhysicsEngine.simulate(p).lesson)
        }
    }

    @Test
    fun matchesIndependentFieldAndHalfPowerReferences() {
        fun check(d: Float, window: WindowFunction, probe: Float, outside: Float, width: Float,
                  grating: Boolean, passed: Boolean, d0: Float? = null) {
            val p = lesson.copy(spacingLambda = d, windowFunction = window)
            val result = RfPhysicsEngine.simulate(p)
            val reading = requireNotNull(result.lesson)
            val metrics = result.metrics
            val label = "$d $window"
            assertEquals(label, probe, reading.probeDb, 0.03f)
            assertEquals(label, outside, reading.outsideDb, 0.04f)
            assertEquals(label, width, metrics.hpbwEPlaneDeg, 0.06f)
            if (d0 != null) assertEquals(label, d0, metrics.directivityDbi, 0.2f)
            assertEquals(label, grating, metrics.hasGratingLobe)
            assertEquals(label, passed, reading.passed)
            assertTrue(label, result.mesh.mainBeamDirX > 0.45f)
            assertEquals(0.552337f, reading.target[0], 1e-6f)
            assertEquals(0.201034f, reading.target[2], 1e-6f)
            assertEquals(-0.558774f, reading.probe[0], 1e-6f)
            assertEquals(reading.target[2], reading.probe[2], 0f)
            for (dir in listOf(reading.target, reading.probe, reading.peak)) {
                assertEquals(3, dir.size)
                assertTrue(dir[1] > 0f)
                assertEquals(1.0, dir.sumOf { it.toDouble() * it }, 1e-6)
            }
            val dot = (0..2).sumOf { reading.target[it].toDouble() * reading.peak[it] }
            assertEquals(Math.toDegrees(acos(dot)), reading.peakAngleDeg.toDouble(), 1e-4)
            assertTrue(reading.peakAngleDeg >= 45f)
            assertTrue(reading.horizonDeg > reading.peakAngleDeg)
            val horizon = Math.toRadians(reading.horizonDeg.toDouble())
            val delta = acos(dot)
            val tangentY = (reading.peak[1] - dot * reading.target[1]) / Math.sin(delta)
            assertEquals(0.0, Math.cos(horizon)*reading.target[1] + Math.sin(horizon)*tangentY, 1e-6)
            assertEquals(360, reading.cut.size)
            assertEquals(PolarSample(0f, 1f, 0f), reading.cut.first())
            val nearPeak = reading.cut[reading.peakAngleDeg.roundToInt()]
            assertEquals(label, outside, nearPeak.relativeDb, 0.06f)
            if (outside > 0f) assertTrue(nearPeak.normalizedLinear > 1f)
        }
        check(0.90f, WindowFunction.UNIFORM, -0.04f, 0.02f, 17.43f, true, false, 17.795f)
        check(0.90f, WindowFunction.CHEBYSHEV, -0.04f, 0.04f, 20.46f, true, false, 16.753f)
        check(0.67f, WindowFunction.UNIFORM, -32.35f, -4.40f, 22.79f, true, false)
        check(0.65f, WindowFunction.UNIFORM, -19.09f, -5.41f, 23.41f, false, false)
        check(0.50f, WindowFunction.UNIFORM, -15.79f, -10.08f, 29.26f, false, true, 16.638f)
        check(0.50f, WindowFunction.CHEBYSHEV, -26.83f, -18.80f, 33.66f, false, false, 15.692f)
    }

    @Test
    fun fourMeasuredPhasorsRecoverProbeAndCannotBypassChallenges() {
        for (w in WindowFunction.entries) for (tick in 50..90) {
            val result = RfPhysicsEngine.simulate(lesson.copy(spacingLambda = tick / 100f, windowFunction = w))
            val r = result.lesson!!
            val c = r.probeColumns
            val real = (0..3).sumOf { c[2*it].toDouble() }
            val imag = (0..3).sumOf { c[2*it+1].toDouble() }
            val total = Math.hypot(real, imag) * Math.pow((r.probe[1]/r.target[1]).toDouble(), .85)
            assertEquals(Math.pow(10.0,r.probeDb/20.0), total, 1e-5)
            for (challenge in RfAdvisorEngine.challenges) {
                assertFalse(challenge.evaluate(result).passed)
            }
        }
    }

    @Test
    fun independentPortExampleAndSeparateHemispheres() {
        val p = SimulationParams(steerThetaDeg = 18f, steerPhiDeg = 25f, windowFunction = WindowFunction.CHEBYSHEV)
        val result = RfPhysicsEngine.simulate(p)
        val grating = RfPhysicsEngine.simulate(p.copy(spacingLambda = 1.2f, steerThetaDeg = 55f))
        assertTrue(grating.metrics.hasGratingLobe)
        assertEquals(result.smithCurve, grating.smithCurve)
        assertEquals(-26f, result.metrics.frontSecondaryDb, .25f)
        assertEquals(-22f, result.metrics.backPeakDb, .2f)
        assertEquals(result.metrics.backPeakDb, result.metrics.peakSidelobeDb, .01f)
        val broadside = RfPhysicsEngine.simulate(SimulationParams())
        assertEquals(-21.938f, broadside.metrics.backPeakDb, .01f)
    }

    @Test
    fun coarseDrawingMeshKeepsTheMeasurementResolution() {
        val p = lesson.copy(spacingLambda = 0.90f)
        val result = RfPhysicsEngine.simulate(p, 16, 24)
        assertEquals(17 * 25, result.mesh.vertexCount)
        assertEquals(17.795f, result.metrics.directivityDbi, 0.2f)
        assertEquals(0.02f, requireNotNull(result.lesson).outsideDb, 0.04f)
    }

    @Test
    fun strongerReplicaDoesNotTakeOverTheLessonBeam() {
        val p = lesson.copy(spacingLambda = 1f)
        val result = RfPhysicsEngine.simulate(p)
        val reading = requireNotNull(result.lesson)
        assertTrue(reading.outsideDb > 0f)
        assertTrue(reading.peak[0] < 0f)
        assertTrue(result.mesh.mainBeamDirX > 0.5f)
        assertTrue(result.ePlaneCut[36].relativeDb < 0f)
        val workbench = RfPhysicsEngine.simulate(p.copy(lesson = false))
        assertTrue(workbench.mesh.mainBeamDirX < 0f)
        assertEquals(workbench.metrics.directivityDbi, result.metrics.directivityDbi, 0.001f)
    }

    @Test
    fun broadBeamMaximizesOnTheIncludedBoundary() {
        val r = requireNotNull(RfPhysicsEngine.simulate(lesson.copy(spacingLambda = 0.20f)).lesson)
        assertEquals(45f, r.peakAngleDeg, 0.001f)
        assertEquals(r.outsideDb, r.cut[45].relativeDb, 0.001f)
        assertFalse(r.passed)
    }
}
