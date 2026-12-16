package com.bykite.fieldlens.rfengine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.ulp

object FieldOverlayGeometry {
    const val PHASE_BUCKET_COUNT: Int = 12
    private const val TWO_PI = 2.0 * PI
    private const val DEG_TO_RAD = PI / 180.0
    private val phaseWheel = intArrayOf(
        0x609AFF, 0x39C9FF, 0x36EAF5, 0x2CE5BE, 0x5DE68A, 0xB5E969,
        0xFFE16A, 0xFFB34F, 0xFF816C, 0xFF80B6, 0xD38BFF, 0x968DFF,
    )

    private fun wrappedPhase(phaseRad: Float): Double {
        if (!phaseRad.isFinite()) return 0.0
        // A full turn rounded to Float can land just below the seam, especially for -2π.
        val turns = round(phaseRad / TWO_PI)
        if (phaseRad.ulp < TWO_PI && (turns * TWO_PI).toFloat() == phaseRad) return 0.0
        val remainder = phaseRad % TWO_PI
        return if (remainder < 0.0) remainder + TWO_PI else remainder
    }

    fun phaseBucketIndex(phaseRad: Float, bucketCount: Int = PHASE_BUCKET_COUNT): Int {
        if (bucketCount <= 1) return 0
        return (wrappedPhase(phaseRad) / TWO_PI * bucketCount).toInt().coerceAtMost(bucketCount - 1)
    }

    fun phaseBucketColorRgb(bucketIndex: Int, bucketCount: Int = PHASE_BUCKET_COUNT): FloatArray {
        val count = bucketCount.coerceAtLeast(1)
        val position = bucketIndex.mod(count) * phaseWheel.size.toDouble() / count
        val i = position.toInt()
        val t = (position - i).toFloat()
        val from = phaseWheel[i]
        val to = phaseWheel[(i + 1) % phaseWheel.size]
        return FloatArray(3) { channel ->
            val shift = 16 - channel * 8
            val a = (from shr shift) and 255
            val b = (to shr shift) and 255
            (a + (b - a) * t) / 255f
        }
    }

    fun hasPhaseGradient(elements: List<AntennaElement>): Boolean {
        if (elements.size < 2) return false
        val first = phaseBucketIndex(elements.first().phaseRad)
        var low = TWO_PI
        var high = 0.0
        for (element in elements) {
            if (phaseBucketIndex(element.phaseRad) != first) return true
            // Within a single bucket the extrema also give the circular spread.
            val phase = wrappedPhase(element.phaseRad)
            low = minOf(low, phase)
            high = maxOf(high, phase)
            if (high - low > 0.05f) return true
        }
        return false
    }

    private class Vec(val x: Double, val y: Double, val z: Double) {
        constructor(a: DoubleArray) : this(a[0], a[1], a[2])
        constructor(a: FloatArray, i: Int) : this(a[i].toDouble(), a[i + 1].toDouble(), a[i + 2].toDouble())

        operator fun plus(v: Vec) = Vec(x + v.x, y + v.y, z + v.z)
        operator fun minus(v: Vec) = Vec(x - v.x, y - v.y, z - v.z)
        operator fun times(s: Double) = Vec(x * s, y * s, z * s)
        fun cross(v: Vec) = Vec(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x)

        fun unitOrNull(): Vec? {
            val length = sqrt(x * x + y * y + z * z)
            return if (length.isFinite() && length > 1e-6) this * (1.0 / length) else null
        }
    }

    private val xAxis = Vec(1.0, 0.0, 0.0)
    private val yAxis = Vec(0.0, 1.0, 0.0)
    private val zAxis = Vec(0.0, 0.0, 1.0)

    private class Ribbons(maxVertices: Int, maxQuads: Int) {
        private val positions = FloatArray(3 * maxVertices)
        private val indices = IntArray(6 * maxQuads)
        private var p = 0
        private var i = 0

        fun vertex(v: Vec) {
            positions[p++] = v.x.toFloat()
            positions[p++] = v.y.toFloat()
            positions[p++] = v.z.toFloat()
        }

        fun quad(a: Int, b: Int, c: Int, d: Int) {
            indices[i++] = a
            indices[i++] = b
            indices[i++] = c
            indices[i++] = a
            indices[i++] = c
            indices[i++] = d
        }

        fun mesh() = RibbonMeshData(
            if (p == positions.size) positions else positions.copyOf(p),
            if (i == indices.size) indices else indices.copyOf(i),
            p / 3, i / 3,
        )
    }

    fun buildPrincipalCutRibbons(
        result: SimulationResult,
        radiusOffsetMeters: Float = 0.0042f,
        halfWidthMeters: Float = 0.0038f,
        stepDeg: Int = 2,
    ): PrincipalCutRibbons {
        val params = result.params
        val mesh = result.mesh
        val phi = params.steerPhiDeg * DEG_TO_RAD
        val step = stepDeg.coerceIn(1, 120)

        fun cut(samples: List<PolarSample>, start: Vec, tangent: Vec, normal: Vec, offset: Double = 0.0, dbOffset: Float = 0f): RibbonMeshData {
            val count = (samples.size + step - 1) / step
            val out = Ribbons(4 * count, 2 * count)
            val width = normal * halfWidthMeters.toDouble()
            for (i in 0 until count) {
                val sample = samples[i * step]
                val alpha = (sample.angleDeg - offset) * DEG_TO_RAD
                val u = start * cos(alpha) + tangent * sin(alpha)
                val r = RfPhysicsEngine.lobeRadius(
                    sample.normalizedLinear, sample.relativeDb + dbOffset, params.scaleMode, params.dynamicRangeDb, mesh.maxRadiusMeters,
                ) + radiusOffsetMeters
                val center = u * r.toDouble()
                out.vertex(center - width)
                out.vertex(center + width)
                out.vertex(u * (r - 0.3f * halfWidthMeters).toDouble())
                out.vertex(u * (r + 1.4f * halfWidthMeters).toDouble())
                val a = 4 * i
                val b = 4 * ((i + 1) % count)
                out.quad(a, a + 1, b + 1, b)
                out.quad(a + 2, a + 3, b + 3, b + 2)
            }
            return out.mesh()
        }

        result.lesson?.let { r ->
            val start = Vec(r.target, 0)
            val normal = start.cross(Vec(r.peak, 0)).unitOrNull() ?: zAxis
            val tangent = normal.cross(start)
            // The chart uses the requested direction as zero. Match the surface's global peak here.
            val strip = cut(r.cut, start, tangent, normal, dbOffset = r.targetToPeakDb)
            return PrincipalCutRibbons(strip, strip)
        }

        if (!RfPhysicsEngine.isPatchUpperHemi(params)) {
            return PrincipalCutRibbons(
                cut(result.ePlaneCut, yAxis, Vec(cos(phi), 0.0, sin(phi)), Vec(-sin(phi), 0.0, cos(phi))),
                cut(result.hPlaneCut, xAxis, zAxis, yAxis),
            )
        }
        val peak = Vec(mesh.mainBeamDirX.toDouble(), mesh.mainBeamDirY.toDouble(), mesh.mainBeamDirZ.toDouble())
            .unitOrNull() ?: yAxis
        val (eE, eH) = RfPhysicsEngine.buildPrincipalCutBasis(phi, peak.x, peak.y, peak.z)
        return PrincipalCutRibbons(
            cut(result.ePlaneCut, peak, Vec(eE), Vec(eH), params.steerThetaDeg.toDouble()),
            cut(result.hPlaneCut, peak, Vec(eH), Vec(eE)),
        )
    }

    fun buildReferenceGhostMesh(
        mesh: LobeMeshData,
        thetaStride: Int = 4,
        phiStride: Int = 6,
        halfWidthMeters: Float = 0.0022f,
        radialOffsetMeters: Float = 0.0024f,
    ): RibbonMeshData {
        val cols = mesh.columns
        if (cols < 2 || mesh.vertexCount / cols < 2) return Ribbons(0, 0).mesh()
        val rows = mesh.vertexCount / cols
        val dt = thetaStride.coerceAtLeast(1)
        val dp = phiStride.coerceAtLeast(1)
        val segments = (rows - 2) / dt * (cols - 1) + ((cols - 2) / dp + 1) * (rows - 1)
        val out = Ribbons(4 * segments, segments)
        var base = 0

        fun point(index: Int): Vec {
            val p = Vec(mesh.positions, 3 * index)
            val radial = p.unitOrNull() ?: Vec(mesh.normals, 3 * index).unitOrNull() ?: yAxis
            return p + radial * radialOffsetMeters.toDouble()
        }

        fun contour(start: Int, stride: Int, count: Int) {
            var previous = point(start)
            for (i in 1 until count) {
                val p0 = previous
                val p1 = point(start + stride * i)
                previous = p1
                val tangent = (p1 - p0).unitOrNull() ?: continue
                val radial = (p0 + p1).unitOrNull() ?: yAxis
                val binormal = tangent.cross(radial).unitOrNull()
                    ?: tangent.cross(yAxis).unitOrNull() ?: tangent.cross(xAxis).unitOrNull() ?: continue
                val width = binormal * halfWidthMeters.toDouble()
                out.vertex(p0 - width)
                out.vertex(p0 + width)
                out.vertex(p1 + width)
                out.vertex(p1 - width)
                out.quad(base, base + 1, base + 2, base + 3)
                base += 4
            }
        }

        // The last column already duplicates the seam, so only parallels use it.
        for (i in dt until rows - 1 step dt) contour(i * cols, 1, cols)
        for (j in 0 until cols - 1 step dp) contour(j, cols, rows)
        return out.mesh()
    }
}
