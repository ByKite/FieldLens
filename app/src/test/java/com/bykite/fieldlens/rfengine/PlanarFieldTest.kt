package com.bykite.fieldlens.rfengine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

class PlanarFieldTest {
    @Test
    fun planarGridAndCutsMatchDirectComplexSum() {
        val scans = listOf(
            SimulationParams() to false,
            SimulationParams(spacingLambda = 0.15f, steerThetaDeg = -18f, steerPhiDeg = 25f) to false,
            SimulationParams(spacingLambda = 0.70f, steerThetaDeg = 30f, steerPhiDeg = 45f) to false,
            SimulationParams(spacingLambda = 0.70f, steerThetaDeg = 30f) to true,
            SimulationParams(spacingLambda = 1.20f, steerThetaDeg = -55f, steerPhiDeg = 137f) to true,
            SimulationParams(spacingLambda = 2f, steerThetaDeg = 30f, steerPhiDeg = 90f) to true,
        )
        for (preset in listOf(ArrayPreset.PA_4X4_5G8, ArrayPreset.PA_8X8_28G)) {
            for (window in WindowFunction.entries) {
                for ((scan, grating) in scans) {
                    val params = scan.copy(preset = preset, windowFunction = window, scaleMode = ScaleMode.LINEAR_POWER)
                    val result = RfPhysicsEngine.simulate(params)
                    assertEquals(params.toString(), grating, result.metrics.hasGratingLobe)
                    checkDirectGrid(result)

                    // Replay the exact Float excitations through the arbitrary-array path.
                    // Steering is already baked in; undo only the E-cut angle offset.
                    val direct = RfPhysicsEngine.simulate(params.copy(customElements = result.elements, steerThetaDeg = 0f))
                    assertEquals(direct.metrics.directivityDbi, result.metrics.directivityDbi, 1e-6f)
                    assertEquals(direct.metrics.peakSidelobeDb, result.metrics.peakSidelobeDb, 1e-6f)
                    assertEquals(direct.metrics.frontToBackDb, result.metrics.frontToBackDb, 1e-6f)
                    assertEquals(direct.metrics.hpbwEPlaneDeg, result.metrics.hpbwEPlaneDeg, 0f)
                    assertEquals(direct.metrics.hpbwHPlaneDeg, result.metrics.hpbwHPlaneDeg, 0f)
                    for (deg in 0 until 360) {
                        val e = (deg - params.steerThetaDeg.toInt() + 360) % 360
                        checkSample(direct.ePlaneCut[e], result.ePlaneCut[deg])
                        checkSample(direct.hPlaneCut[deg], result.hPlaneCut[deg])
                    }
                }
            }
        }
    }

    private fun checkSample(expected: PolarSample, actual: PolarSample) {
        val tolerance = maxOf(1e-13f, Math.ulp(expected.normalizedLinear))
        assertEquals(expected.normalizedLinear, actual.normalizedLinear, tolerance)
        assertEquals(expected.relativeDb, actual.relativeDb, 1e-6f)
    }

    private fun checkDirectGrid(result: SimulationResult) {
        val mesh = result.mesh
        assertEquals(45 * 69, mesh.vertexCount)
        val field = DoubleArray(mesh.vertexCount)
        var peak = 0.0
        var peakX = 0.0
        var peakY = 0.0
        var peakZ = 0.0
        for (idx in field.indices) {
            val theta = (idx / 69) * (PI / 44)
            val phi = (idx % 69) * (2 * PI / 68)
            val x = sin(theta) * cos(phi)
            val y = cos(theta)
            val z = sin(theta) * sin(phi)
            var re = 0.0
            var im = 0.0
            for (el in result.elements) {
                val phase = 2 * PI * (el.xLambda * x + el.yLambda * y + el.zLambda * z) + el.phaseRad
                re += el.amplitude * cos(phase)
                im += el.amplitude * sin(phase)
            }
            field[idx] = hypot(re, im) * if (y > 0) y.pow(0.85) else 0.08 * abs(y)
            if (field[idx] > peak) {
                peak = field[idx]
                peakX = x
                peakY = y
                peakZ = z
            }
        }
        assertEquals(peakX.toFloat(), mesh.mainBeamDirX, 0f)
        assertEquals(peakY.toFloat(), mesh.mainBeamDirY, 0f)
        assertEquals(peakZ.toFloat(), mesh.mainBeamDirZ, 0f)
        for (idx in field.indices) {
            val rgba = RfPhysicsEngine.thermalColor((field[idx] / peak).toFloat())
            for (c in rgba.indices) assertEquals(rgba[c], mesh.colors[idx * 4 + c], 1e-7f)
        }
    }

    @Test
    fun customArrayUsesPatchCutsEvenAfterDipoleSelection() {
        val params = SimulationParams(
            steerThetaDeg = 22f, steerPhiDeg = 47f, scaleMode = ScaleMode.LINEAR_POWER,
            customElements = listOf(
                AntennaElement(0f, 0f, 0f, 1f, 0f),
                AntennaElement(0.33f, 0.15f, -0.2f, 0.8f, 0.2f),
                AntennaElement(-0.5f, 0f, 0.3f, 0.45f, -0.6f),
            ),
        )
        val reference = RfPhysicsEngine.simulate(params)
        checkDirectGrid(reference)
        val imported = RfPhysicsEngine.simulate(params.copy(preset = ArrayPreset.HALF_WAVE_DIPOLE))
        assertEquals(reference.ePlaneCut, imported.ePlaneCut)
        assertEquals(reference.hPlaneCut, imported.hPlaneCut)
        assertTrue(imported.metrics.hpbwHPlaneDeg < 360f)
        assertEquals(reference.metrics.peakSidelobeDb, imported.metrics.peakSidelobeDb, 0f)
    }

    @Test
    fun cachedGridNeverSharesOutputBuffers() {
        val params = SimulationParams()
        val a = RfPhysicsEngine.simulate(params, 19, 31).mesh
        val b = RfPhysicsEngine.simulate(params, 19, 31).mesh
        assertEquals(20 * 32, b.vertexCount)
        assertNotSame(a.positions, b.positions)
        assertNotSame(a.normals, b.normals)
        assertNotSame(a.uvs, b.uvs)
        assertNotSame(a.colors, b.colors)
        assertNotSame(a.triangleIndices, b.triangleIndices)
        assertNotSame(RfPhysicsEngine.thermalColor(0f), RfPhysicsEngine.thermalColor(0f))
        RfPhysicsEngine.simulate(params, 31, 19)
        assertArrayEquals(a.positions, RfPhysicsEngine.simulate(params, 19, 31).mesh.positions, 0f)
    }
}
