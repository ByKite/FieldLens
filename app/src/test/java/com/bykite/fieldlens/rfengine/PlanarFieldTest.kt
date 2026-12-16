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
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class PlanarFieldTest {
    @Test
    fun narrowPolarBeamUsesSolidAngleQuadrature() {
        val p = SimulationParams(preset = ArrayPreset.PA_8X8_28G, spacingLambda = .67f)
        // 160-point Gauss-Legendre on each hemisphere, 720 azimuths (verify_reference.py).
        assertEquals(25.514965f, RfPhysicsEngine.simulate(p).metrics.directivityDbi, .02f)
    }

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
                    val peakCorrectionDb = checkDirectGrid(result)
                    // The custom path still normalizes at a mesh vertex; compare radiated power
                    // after accounting for the refined peak, using the exact Float excitations.
                    val direct = RfPhysicsEngine.simulate(params.copy(customElements = result.elements, steerThetaDeg = 0f))
                    assertEquals(direct.metrics.directivityDbi + peakCorrectionDb, result.metrics.directivityDbi, 4e-6f)
                    assertEquals(direct.metrics.peakSidelobeDb - peakCorrectionDb, result.metrics.peakSidelobeDb, 4e-6f)
                }
            }
        }
    }

    private fun checkDirectGrid(result: SimulationResult): Float {
        val mesh = result.mesh
        assertEquals(45 * 69, mesh.vertexCount)
        fun direct(x: Double, y: Double, z: Double): Double {
            var re = 0.0
            var im = 0.0
            for (el in result.elements) {
                val phase = 2 * PI * (el.xLambda * x + el.yLambda * y + el.zLambda * z) + el.phaseRad
                re += el.amplitude * cos(phase)
                im += el.amplitude * sin(phase)
            }
            return hypot(re, im) * if (y > 0) y.pow(0.85) else 0.08 * abs(y)
        }
        val field = DoubleArray(mesh.vertexCount) { idx ->
            val theta = (idx / 69) * (PI / 44)
            val phi = (idx % 69) * (2 * PI / 68)
            direct(sin(theta) * cos(phi), cos(theta), sin(theta) * sin(phi))
        }
        val dir = doubleArrayOf(mesh.mainBeamDirX.toDouble(), mesh.mainBeamDirY.toDouble(), mesh.mainBeamDirZ.toDouble())
        val length = sqrt(dir.sumOf { it * it })
        assertEquals(1.0, length, 1e-7)
        val (x, y, z) = DoubleArray(3) { dir[it] / length }
        val peak = direct(x, y, z)
        val gridPeak = field.max()
        assertTrue(peak >= gridPeak - 1e-6)
        for (idx in field.indices) {
            val rgba = RfPhysicsEngine.thermalColor((field[idx] / peak).toFloat())
            for (c in rgba.indices) assertEquals(rgba[c], mesh.colors[idx * 4 + c], 5e-7f)
        }
        val back = -20 * log10(direct(-x, -y, -z) / peak)
        assertEquals(back.toFloat().coerceIn(0f, 40f), result.metrics.frontToBackDb, 0.0002f)
        val (e, h) = RfPhysicsEngine.buildPrincipalCutBasis(Math.toRadians(result.params.steerPhiDeg.toDouble()), x, y, z)
        fun checkCut(cut: List<PolarSample>, axis: DoubleArray, offset: Int, width: Float) {
            fun ratio(deg: Double): Double {
                val c = cos(Math.toRadians(deg))
                val s = sin(Math.toRadians(deg))
                return direct(c * x + s * axis[0], c * y + s * axis[1], c * z + s * axis[2]) / peak
            }
            for ((i, sample) in cut.withIndex()) {
                val linear = ratio((i - offset).toDouble())
                assertEquals(linear.coerceAtMost(1.0).toFloat(), sample.normalizedLinear, 2e-6f)
                assertEquals((20 * log10(linear)).coerceIn(-45.0, 0.0).toFloat(), sample.relativeDb, 0.003f)
            }
            fun halfWidth(sign: Int): Double {
                var angle = 0.0
                while (angle < 180 && ratio(sign * angle) >= sqrt(0.5)) angle += 0.02
                return angle
            }
            assertEquals(halfWidth(-1) + halfWidth(1), width.toDouble(), 0.3)
        }
        checkCut(result.ePlaneCut, e, result.params.steerThetaDeg.toInt(), result.metrics.hpbwEPlaneDeg)
        checkCut(result.hPlaneCut, h, 0, result.metrics.hpbwHPlaneDeg)
        return (20 * log10(peak / gridPeak)).toFloat()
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
