package com.bykite.fieldlens.rfengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class FieldOverlayGeometryTest {
    private val steered = SimulationParams(steerThetaDeg = 18f, steerPhiDeg = 25f)
    private val presets = ArrayPreset.entries.map {
        SimulationParams(preset = it, frequencyGhz = it.defaultFreqGhz, spacingLambda = it.defaultSpacingLambda)
    }

    private fun assertValid(mesh: RibbonMeshData) {
        assertTrue(mesh.vertexCount > 0 && mesh.triangleCount > 0)
        assertEquals(mesh.vertexCount * 3, mesh.positions.size)
        assertEquals(mesh.triangleCount * 3, mesh.triangleIndices.size)
        assertTrue(mesh.positions.all { it.isFinite() })
        assertTrue(mesh.triangleIndices.all { it in 0 until mesh.vertexCount })
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun length(a: FloatArray) = sqrt(dot(a, a))
    private fun center(strip: RibbonMeshData, sample: Int): FloatArray {
        val p = strip.positions
        val i = sample * 12
        return FloatArray(3) { (p[i + it] + p[i + 3 + it]) / 2f }
    }

    private fun normal(strip: RibbonMeshData): FloatArray {
        val edge = FloatArray(3) { strip.positions[it + 3] - strip.positions[it] }
        val width = length(edge)
        assertEquals(0.0076f, width, 1e-6f)
        return FloatArray(3) { edge[it] / width }
    }

    @Test
    fun closedCutsFollowSamplesForEveryArrayAndScale() {
        val (_, elements) = RfAdvisorEngine.parseCustomArrayJson(RfAdvisorEngine.sampleCustomJson).getOrThrow()
        val arrays = presets + listOf(steered, steered.copy(spacingLambda = 1.20f), steered.copy(customElements = elements))
        for (params in arrays) for (mode in ScaleMode.entries) {
            val result = RfPhysicsEngine.simulate(params.copy(scaleMode = mode), maxRadiusMeters = 0.42f)
            val cuts = FieldOverlayGeometry.buildPrincipalCutRibbons(result, stepDeg = 7)
            for ((ribbon, samples) in listOf(cuts.ePlane to result.ePlaneCut, cuts.hPlane to result.hPlaneCut)) {
                assertValid(ribbon)
                val degrees = 0 until 360 step 7
                assertEquals(4 * degrees.count(), ribbon.vertexCount)
                assertEquals(4 * degrees.count(), ribbon.triangleCount)
                assertTrue(ribbon.triangleIndices.takeLast(12).containsAll(listOf(0, 1, 2, 3)))
                val n = normal(ribbon)
                for ((i, deg) in degrees.withIndex()) {
                    val sample = samples[deg]
                    val weight = if (mode == ScaleMode.LOG_DB) (1f + sample.relativeDb / 30f).coerceAtLeast(0f)
                        else sample.normalizedLinear
                    val radius = 0.022f + weight * (0.42f - 0.022f) + 0.0042f
                    val position = center(ribbon, i)
                    assertEquals(radius, length(position), 1e-6f)
                    assertEquals(0f, dot(n, position), 3e-6f)
                    val fin = i * 12 + 6
                    assertEquals(radius - 0.3f * 0.0038f, length(ribbon.positions.copyOfRange(fin, fin + 3)), 1e-6f)
                    assertEquals(radius + 1.4f * 0.0038f, length(ribbon.positions.copyOfRange(fin + 3, fin + 6)), 1e-6f)
                }
            }
        }
    }

    @Test
    fun nonPatchUsesSteeringMeridianAndHorizontalEquator() {
        val result = RfPhysicsEngine.simulate(steered.copy(preset = ArrayPreset.UCA_8EL))
        val cuts = FieldOverlayGeometry.buildPrincipalCutRibbons(result)
        val phi = 25 * PI / 180
        val e90 = center(cuts.ePlane, 45)
        assertEquals(cos(phi).toFloat(), e90[0] / length(e90), 1e-6f)
        assertEquals(sin(phi).toFloat(), e90[2] / length(e90), 1e-6f)
        val h90 = center(cuts.hPlane, 45)
        assertEquals(1f, h90[2] / length(h90), 1e-6f)
    }

    @Test
    fun orthogonalSteeredCutsPassThroughActualMainBeam() {
        val result = RfPhysicsEngine.simulate(steered)
        val mesh = result.mesh
        val direction = floatArrayOf(mesh.mainBeamDirX, mesh.mainBeamDirY, mesh.mainBeamDirZ)
        val cuts = FieldOverlayGeometry.buildPrincipalCutRibbons(result)
        assertEquals(0f, dot(normal(cuts.ePlane), normal(cuts.hPlane)), 1e-5f)
        for (point in listOf(center(cuts.ePlane, 18 / 2), center(cuts.hPlane, 0))) {
            val error = FloatArray(3) { point[it] - (mesh.maxRadiusMeters + 0.0042f) * direction[it] }
            assertTrue("Missed peak by ${length(error)} m", length(error) < 0.015f)
        }
    }

    @Test
    fun wideSpacingProducesStrongLobeOutsideBothCuts() {
        val result = RfPhysicsEngine.simulate(steered.copy(spacingLambda = 1.20f, scaleMode = ScaleMode.LINEAR_POWER))
        assertTrue(result.metrics.hasGratingLobe)
        val cuts = FieldOverlayGeometry.buildPrincipalCutRibbons(result)
        val e = normal(cuts.ePlane)
        val h = normal(cuts.hPlane)
        val mesh = result.mesh
        assertTrue((0 until mesh.vertexCount).any { i ->
            val v = mesh.positions.copyOfRange(3 * i, 3 * i + 3)
            length(v) > 0.75f * mesh.maxRadiusMeters && abs(dot(v, e)) > 0.08f && abs(dot(v, h)) > 0.08f
        })
    }

    @Test
    fun referenceCageCoversPresetsAndExtremeScansWithoutDuplicatingSeam() {
        for (preset in presets) for (theta in listOf(0f, -89f, 89f)) {
            val mesh = RfPhysicsEngine.simulate(preset.copy(steerThetaDeg = theta, steerPhiDeg = 45f)).mesh
            val cage = FieldOverlayGeometry.buildReferenceGhostMesh(mesh)
            assertValid(cage)
            // Default 44 × 68 grid: ten interior parallels and twelve meridians.
            assertEquals((10 * 68 + 12 * 44) * 2, cage.triangleCount)
            val limit = 1.05f * (mesh.maxRadiusMeters + 0.0024f + 0.0022f)
            for (i in cage.positions.indices step 3) {
                assertTrue(length(cage.positions.copyOfRange(i, i + 3)) <= limit)
            }
        }
    }

    @Test
    fun referenceCageSkipsCollapsedSegmentsAndHandlesRadialTangents() {
        val source = RfPhysicsEngine.simulate(steered).mesh
        val points = FloatArray(source.positions.size)
        val normals = FloatArray(points.size) { if (it % 3 == 1) 1f else 0f }
        points[1] = 0.1f
        val cage = FieldOverlayGeometry.buildReferenceGhostMesh(source.copy(positions = points, normals = normals))
        assertValid(cage)
        assertEquals(2, cage.triangleCount)
        assertEquals(0.1024f, cage.positions[1], 1e-6f)
        assertEquals(0.0024f, cage.positions[7], 1e-6f)
    }

    @Test
    fun phaseBucketsWrapAcrossZeroAndRejectInvalidInputs() {
        for (phase in listOf(0f, -0f, (2 * PI).toFloat(), (-2 * PI).toFloat(), (100 * PI).toFloat(),
            (-100 * PI).toFloat(), Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals("phase=$phase", 0, FieldOverlayGeometry.phaseBucketIndex(phase))
        }
        assertEquals(11, FieldOverlayGeometry.phaseBucketIndex(-0.001f))
        assertEquals(0, FieldOverlayGeometry.phaseBucketIndex(3f, 0))
        assertEquals(0, FieldOverlayGeometry.phaseBucketIndex(3f, 1))
        assertEquals(4, FieldOverlayGeometry.phaseBucketIndex(PI.toFloat(), 8))
        assertTrue(FieldOverlayGeometry.phaseBucketIndex(Float.MAX_VALUE) in 0..11)
    }

    @Test
    fun phasePaletteIsBrightDistinctAndContinuousAcrossSeam() {
        val count = FieldOverlayGeometry.PHASE_BUCKET_COUNT
        val colors = List(count) { FieldOverlayGeometry.phaseBucketColorRgb(it) }
        for ((i, rgb) in colors.withIndex()) {
            assertEquals(3, rgb.size)
            assertTrue(rgb.all { it in 0f..1f } && rgb.max() > 0.85f)
            val next = colors[(i + 1) % count]
            assertTrue(length(FloatArray(3) { rgb[it] - next[it] }) in 0.1f..0.45f)
            val wrapped = FieldOverlayGeometry.phaseBucketColorRgb(i - count)
            assertTrue(rgb !== wrapped && rgb.contentEquals(wrapped))
        }
    }

    @Test
    fun phaseGradientDistinguishesBroadsideAndSteering() {
        val flat = RfPhysicsEngine.buildElements(steered.copy(steerThetaDeg = 0f))
        assertFalse(FieldOverlayGeometry.hasPhaseGradient(flat))
        assertTrue(FieldOverlayGeometry.hasPhaseGradient(RfPhysicsEngine.buildElements(steered)))
        assertTrue(FieldOverlayGeometry.hasPhaseGradient(flat + flat.first().copy(phaseRad = 0.06f)))
        assertFalse(FieldOverlayGeometry.hasPhaseGradient(flat + flat.first().copy(phaseRad = 0.04f)))
    }
}
