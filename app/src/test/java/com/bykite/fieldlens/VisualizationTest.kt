package com.bykite.fieldlens

import com.bykite.fieldlens.rfengine.*
import com.bykite.fieldlens.spatial.ArrayFootprint
import com.bykite.fieldlens.ui.polarRadius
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
