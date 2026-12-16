package com.bykite.fieldlens

import com.bykite.fieldlens.rfengine.*
import com.bykite.fieldlens.spatial.ArrayFootprint
import com.bykite.fieldlens.ui.polarRadius
import com.bykite.fieldlens.ui.powerLabel
import com.bykite.fieldlens.ui.probeCycle
import com.bykite.fieldlens.ui.HemisphereProjection
import com.bykite.fieldlens.spatial.sectionFan
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VisualizationTest {
    @Test fun lowToHighFieldNeverReversesLuminance() {
        fun linear(c: Float) = if (c < .04045f) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        var previous = -1.0
        for (i in 0..255) {
            val (r, g, b) = RfPhysicsEngine.thermalColor(i / 255f)
            val y = .2126 * linear(r) + .7152 * linear(g) + .0722 * linear(b)
            assertTrue("luminance reversal at $i", y > previous)
            previous = y
        }
    }

    @Test fun polarAndVolumeUseTheSameAmplitudeAtTheDipoleMeridian() {
        for (mode in ScaleMode.entries) {
            val result = RfPhysicsEngine.simulate(SimulationParams(preset = ArrayPreset.HALF_WAVE_DIPOLE, scaleMode = mode),
                thetaSteps = 36, phiSteps = 48)
            val mesh = result.mesh
            for (theta in 0..180 step 5) {
                val texel = mesh.uvs[2 * (theta / 5) * mesh.columns] * 256f - .5f
                assertEquals(texel / 255f, polarRadius(result.ePlaneCut[theta], mode, 30f), .00001f)
            }
        }
        val half = PolarSample(0f, .5f, -6.0206f)
        assertEquals(.5f, polarRadius(half, ScaleMode.LINEAR_POWER, 30f), 0f)
        assertEquals(.79931f, polarRadius(half, ScaleMode.LOG_DB, 30f), .0001f)
    }

    @Test fun readoutsShowRelativePowerWithoutHidingOvershoot() {
        assertEquals("100%", 0f.powerLabel())
        assertEquals("200%", 3.0103f.powerLabel())
        assertEquals("0.06%", (-32.35f).powerLabel())
        assertEquals("9.8%", (-10.08f).powerLabel())
        assertEquals("<0.01%", (-60f).powerLabel())
    }

    @Test fun projectedDiskInterpolatesAndRefreshesOnTheSameGrid() {
        val rows = 49
        val cols = 69
        val view = HemisphereProjection(cols,rows)
        val n = view.n
        val colors = IntArray(256) { it+1 }
        val uv = FloatArray(rows*cols*2) { (it/2/cols).toFloat()/(rows-1) }
        val pixels = view.pixels(uv,colors)
        assertEquals(0, pixels.first())
        for (i in pixels.indices step 29) {
            val x = (2.0*(i%n)+1)/n-1
            val z = (2.0*(i/n)+1)/n-1
            val d = hypot(x,z)
            if (d > 1) assertEquals(0, pixels[i])
            else assertEquals(asin(d)/PI*256, (pixels[i]-1).toDouble(), 1.0001)
        }
        uv.fill(.5f)
        assertEquals(129,view.pixels(uv,colors)[n*n/2+n/2])
    }

    @Test fun fixedScaleAndTwentyOverlaysFollowLiveMeasurements() {
        fun at(percent: Int, index: Int = 0) = RfPhysicsEngine.simulate(SimulationParams(
            steerThetaDeg = 36f, steerPhiDeg = 20f, spacingLambda = percent / 100f,
            windowFunction = WindowFunction.entries[index % 2], dynamicRangeDb = 24f, lesson = true))
        fun span(r: SimulationResult) = ArrayFootprint(r.elements, true).scale *
            (r.elements.last().xLambda - r.elements.first().xLambda)
        assertEquals(5f/9f, span(at(50)) / span(at(90)), .0001f)
        repeat(20) { i ->
            val result = at(50 + 2*i, i)
            assertTrue(at(90, i).mesh.mainBeamDirX > .45f)
            val lesson = result.lesson!!
            val cycle = probeCycle(lesson.probeColumns)
            for (wave in cycle) assertEquals(wave.first(), wave.last(), 1e-6f)
            val afPower = cycle.last().take(80).sumOf { it.toDouble()*it } / 40
            val elementPower = (lesson.probe[1]/lesson.target[1]).toDouble().pow(1.7)
            assertEquals(10.0.pow(lesson.probeDb/10.0), afPower*elementPower, .00001)
            val ribbon = FieldOverlayGeometry.buildPrincipalCutRibbons(result, radiusOffsetMeters = 0f).ePlane
            val fan = sectionFan(ribbon, result.mesh.maxRadiusMeters)
            assertEquals(180*6, fan.triangles.size)
            assertEquals(0, fan.triangles.last())
            for (sample in 0 until 180) {
                val center = FloatArray(3) { k ->
                    val off = sample * 12 + k
                    (ribbon.positions[off] + ribbon.positions[off+3]) / 2
                }
                val theta = sample * 2f
                val radius = sqrt(center.sumOf { it.toDouble()*it })
                val level = (radius - .022) / (.36 - .022) * 24 - 24
                val expected = (lesson.cut[sample * 2].relativeDb + lesson.targetToPeakDb).coerceIn(-24f,0f)
                assertEquals(expected.toDouble(), level, .0001)
                for (k in 0..2) assertEquals(center[k], fan.positions[3*sample+k], .000001f)
                val t = ((fan.u[sample]*256f - .5f)/255f).coerceIn(0f,1f)
                assertEquals(expected, t*24 - 24, .0001f)
                val dot = (0..2).sumOf { center[it].toDouble()*lesson.target[it] } / radius
                assertEquals(cos(Math.toRadians(theta.toDouble())), dot, 1e-5)
            }
        }
    }

    @Test fun taperChangesPadHeightAndKeepsTheFootprint() {
        val p = SimulationParams()
        val a = RfPhysicsEngine.buildElements(p)
        val b = RfPhysicsEngine.buildElements(p.copy(windowFunction = WindowFunction.CHEBYSHEV))
        val before = ArrayFootprint(a)
        val after = ArrayFootprint(b)
        assertEquals(before.width, after.width, 0f)
        assertTrue(before.height(a.first()) > after.height(b.first()))
        assertEquals(before.height(a[5]), after.height(b[5]), 1e-6f)
        val scaled = b.map { it.copy(amplitude = it.amplitude * .01f) }
        assertEquals(after.height(b.first()), ArrayFootprint(scaled).height(scaled.first()), 1e-6f)
    }
}
