package com.bykite.fieldlens.rfengine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin 3D Electromagnetics & Phased Array Radiation Engine.
 *
 * Coordinate convention (PICO Spatial Y-up):
 * - Horizontal planar arrays lie in the XZ plane (y = 0), broadside along +Y.
 * - Spherical angles: theta in [0, pi] from +Y (zenith); phi in [0, 2*pi] in XZ plane from +X toward +Z:
 *   ux = sin(theta) * cos(phi)
 *   uy = cos(theta)
 *   uz = sin(theta) * sin(phi)
 */
object RfPhysicsEngine {
    internal const val MIN_LOBE_RADIUS_METERS = 0.022f
    private const val TWO_PI = 2.0 * PI
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val EPS = 1e-9

    // Only the last resolution is retained. Its arrays are read-only after publication.
    @Volatile private var cachedGrid: DirectionGrid? = null

    private class DirectionGrid(val rows: Int, val cols: Int) {
        val x = DoubleArray(rows * cols)
        val y = DoubleArray(rows * cols)
        val z = DoubleArray(rows * cols)

        init {
            val dTheta = PI / (rows - 1)
            val dPhi = TWO_PI / (cols - 1)
            for (j in 0 until cols) {
                val cosP = cos(j * dPhi)
                val sinP = sin(j * dPhi)
                for (i in 0 until rows) {
                    val idx = i * cols + j
                    val sinT = sin(i * dTheta)
                    x[idx] = sinT * cosP
                    y[idx] = cos(i * dTheta)
                    z[idx] = sinT * sinP
                }
            }
        }
    }

    fun simulate(
        params: SimulationParams,
        thetaSteps: Int = 44,
        phiSteps: Int = 68,
        maxRadiusMeters: Float = 0.36f,
    ): SimulationResult {
        val safeThetaSteps = thetaSteps.coerceIn(16, 96)
        val safePhiSteps = phiSteps.coerceIn(24, 144)
        val field = Field(params)
        val elements = field.elements

        val rows = safeThetaSteps + 1
        val cols = safePhiSteps + 1
        val fieldMag = DoubleArray(rows * cols)
        val grid = cachedGrid?.takeIf { it.rows == rows && it.cols == cols }
            ?: DirectionGrid(rows, cols).also { cachedGrid = it }
        val dirX = grid.x
        val dirY = grid.y
        val dirZ = grid.z

        val dTheta = PI / safeThetaSteps
        val dPhi = TWO_PI / safePhiSteps

        var maxField = 0.0
        var peakIdx = 0

        for (i in 0 until rows) {
            val ef = elementFactor(field.kind, dirY[i * cols], i * dTheta)
            for (j in 0 until cols) {
                val idx = i * cols + j
                val eVal = field.factor(dirX[idx], dirY[idx], dirZ[idx]) * ef
                fieldMag[idx] = eVal
                if (eVal > maxField) {
                    maxField = eVal
                    peakIdx = idx
                }
            }
        }
        // Symmetric peaks can differ by a few ulps. Preserve the direct sum's scan order.
        if (field.planar != null) {
            val threshold = maxField - 1e-12 * elements.size
            maxField = 0.0
            for (idx in fieldMag.indices) {
                if (fieldMag[idx] < threshold || idx in 1 until cols) continue
                val exact = directFactor(dirX[idx], dirY[idx], dirZ[idx], elements) *
                    elementFactor(field.kind, dirY[idx], (idx / cols) * dTheta)
                if (exact > maxField) {
                    maxField = exact
                    peakIdx = idx
                }
            }
        }
        // Relative field strength must not depend on the absolute excitation scale.
        val normDenom = if (maxField > 0.0) maxField else 1.0

        // 1. Numerical Spherical Integration for Directivity D0 = 4*pi * U_max / Prad
        var radiatedPowerIntegral = 0.0
        for (i in 0 until safeThetaSteps) {
            val thetaMid = (i + 0.5) * dTheta
            val sinMid = sin(thetaMid)
            for (j in 0 until safePhiSteps) {
                val e00 = fieldMag[i * cols + j] / normDenom
                val e10 = fieldMag[(i + 1) * cols + j] / normDenom
                val e01 = fieldMag[i * cols + (j + 1)] / normDenom
                val e11 = fieldMag[(i + 1) * cols + (j + 1)] / normDenom
                val uAvg = 0.25 * (e00 * e00 + e10 * e10 + e01 * e01 + e11 * e11)
                radiatedPowerIntegral += uAvg * sinMid * dTheta * dPhi
            }
        }
        val directivityLinear = if (radiatedPowerIntegral > EPS) (4.0 * PI) / radiatedPowerIntegral else 1.0
        val directivityDbi = (10.0 * log10(max(directivityLinear, 1.0))).toFloat().coerceIn(0f, 38f)

        val peakUx = dirX[peakIdx]
        val peakUy = dirY[peakIdx]
        val peakUz = dirZ[peakIdx]

        // 2. Front-to-Back Ratio
        val backField = field.magnitude(
            -peakUx,
            -peakUy,
            -peakUz,
            acos((-peakUy).coerceIn(-1.0, 1.0)),
        ) / normDenom
        val frontToBackDb = (-20.0 * log10(max(backField, 1e-2))).toFloat().coerceIn(0f, 40f)

        // 3. E-Plane & H-Plane Principal Polar Cuts passing through the actual main beam peak
        val cutPhiRad = params.steerPhiDeg * DEG_TO_RAD
        val ePlaneCut = sampleEPlaneCut(
            params = params,
            cutPhiRad = cutPhiRad,
            peakUx = peakUx,
            peakUy = peakUy,
            peakUz = peakUz,
            field = field,
            normDenom = normDenom,
        )
        val hPlaneCut = sampleHPlaneCut(
            cutPhiRad = cutPhiRad,
            peakUx = peakUx,
            peakUy = peakUy,
            peakUz = peakUz,
            field = field,
            normDenom = normDenom,
        )

        val hpbwE = computeHpbwDeg(ePlaneCut)
        val hpbwH = if (field.kind == ElementPatternKind.VERTICAL_HALF_WAVE_DIPOLE) 360f else computeHpbwDeg(hPlaneCut)

        // 4. Peak Sidelobe Level (SLL) & Grating Lobe Detection
        val mainExclusionAngleRad = computeMainLobeExclusionRad(field.kind, hpbwE, hpbwH)
        val cosExclusion = cos(mainExclusionAngleRad)
        var maxSecondaryLinear = 0.0

        for (i in 1 until safeThetaSteps) {
            for (j in 0 until safePhiSteps) {
                val idx = i * cols + j
                val c = fieldMag[idx] / normDenom
                val dot = dirX[idx] * peakUx + dirY[idx] * peakUy + dirZ[idx] * peakUz
                if (dot >= cosExclusion) continue

                // Check 8-neighborhood local maximum on spherical grid
                val jm = if (j == 0) safePhiSteps - 1 else j - 1
                val jp = if (j == safePhiSteps - 1) 0 else j + 1
                val isLocalPeak =
                    c >= fieldMag[(i - 1) * cols + j] / normDenom &&
                        c >= fieldMag[(i + 1) * cols + j] / normDenom &&
                        c >= fieldMag[i * cols + jm] / normDenom &&
                        c >= fieldMag[i * cols + jp] / normDenom &&
                        c >= fieldMag[(i - 1) * cols + jm] / normDenom &&
                        c >= fieldMag[(i - 1) * cols + jp] / normDenom &&
                        c >= fieldMag[(i + 1) * cols + jm] / normDenom &&
                        c >= fieldMag[(i + 1) * cols + jp] / normDenom

                if (isLocalPeak && c > maxSecondaryLinear) {
                    maxSecondaryLinear = c
                }
            }
        }
        val peakSidelobeDb = if (maxSecondaryLinear <= 1e-4) {
            -45f
        } else {
            (20.0 * log10(maxSecondaryLinear)).toFloat().coerceIn(-45f, 0f)
        }

        val theta0SignedRad = params.steerThetaDeg * DEG_TO_RAD
        val phi0Rad = params.steerPhiDeg * DEG_TO_RAD
        val gratingMargin = (1.0 / (1.0 + abs(sin(theta0SignedRad)))).toFloat()
        val hasGratingLobe = detectGratingLobe(
            params = params,
            theta0SignedRad = theta0SignedRad,
            phi0Rad = phi0Rad,
        )

        // 5. Active Scan Impedance & Smith Chart Curve (RLC + Scan Blindness Approximation)
        val smithCurve = buildSmithCurve(params, hasGratingLobe)
        val centerSmith = smithCurve[smithCurve.size / 2]

        // 6. Pole-Safe 3D Spherical Lobe Mesh Generation
        val mesh = buildLobeMesh(
            rows = rows,
            cols = cols,
            fieldMag = fieldMag,
            normDenom = normDenom,
            dirX = dirX,
            dirY = dirY,
            dirZ = dirZ,
            params = params,
            maxRadiusMeters = maxRadiusMeters,
            peakUx = peakUx.toFloat(),
            peakUy = peakUy.toFloat(),
            peakUz = peakUz.toFloat(),
        )

        val metrics = RfMetrics(
            directivityDbi = directivityDbi,
            hpbwEPlaneDeg = hpbwE,
            hpbwHPlaneDeg = hpbwH,
            peakSidelobeDb = peakSidelobeDb,
            hasGratingLobe = hasGratingLobe,
            gratingLobeMarginLambda = gratingMargin,
            activeVswr = centerSmith.vswr,
            activeS11Db = centerSmith.s11Db,
            frontToBackDb = frontToBackDb,
            elementCount = elements.size,
        )

        return SimulationResult(
            params = params,
            elements = elements,
            metrics = metrics,
            ePlaneCut = ePlaneCut,
            hPlaneCut = hPlaneCut,
            smithCurve = smithCurve,
            mesh = mesh,
        )
    }

    // Equally spaced sRGB stops with increasing relative luminance, shared by mesh and legend.
    private val spectrum = intArrayOf(0x242864, 0x2254AC, 0x087DBD, 0x00A5BC, 0x33C6B3, 0xFFCB52, 0xFFF3D2)

    fun thermalColor(tRaw: Float): FloatArray = FloatArray(4).also { writeThermalColor(tRaw, it, 0) }

    private fun writeThermalColor(tRaw: Float, out: FloatArray, offset: Int) {
        val x = tRaw.coerceIn(0f, 1f) * spectrum.lastIndex
        val i = x.toInt().coerceAtMost(spectrum.lastIndex - 1)
        val a = spectrum[i]
        val b = spectrum[i + 1]
        val f = x - i
        for (c in 0..2) {
            val shift = 16 - c * 8
            val start = (a shr shift) and 255
            out[offset + c] = (start + (((b shr shift) and 255) - start) * f) / 255f
        }
        out[offset + 3] = 1f
    }

    private enum class ElementPatternKind {
        PATCH_UPPER_HEMI,
        VERTICAL_HALF_WAVE_DIPOLE,
        ISOTROPIC_MILD_VERTICAL,
        YAGI_DIPOLE,
    }

    internal fun isPatchUpperHemi(params: SimulationParams): Boolean =
        resolveElementPattern(params) == ElementPatternKind.PATCH_UPPER_HEMI

    private fun resolveElementPattern(params: SimulationParams): ElementPatternKind {
        if (params.customElements != null) return ElementPatternKind.PATCH_UPPER_HEMI
        return when (params.preset) {
            ArrayPreset.HALF_WAVE_DIPOLE -> ElementPatternKind.VERTICAL_HALF_WAVE_DIPOLE
            ArrayPreset.YAGI_4EL -> ElementPatternKind.YAGI_DIPOLE
            ArrayPreset.UCA_8EL -> ElementPatternKind.ISOTROPIC_MILD_VERTICAL
            ArrayPreset.PA_4X4_5G8,
            ArrayPreset.PA_8X8_28G,
            ArrayPreset.TWO_SOURCE_GRATING,
            -> ElementPatternKind.PATCH_UPPER_HEMI
        }
    }

    internal fun buildElements(params: SimulationParams): List<AntennaElement> {
        val theta0 = params.steerThetaDeg * DEG_TO_RAD
        val phi0 = params.steerPhiDeg * DEG_TO_RAD
        val ux0 = sin(theta0) * cos(phi0)
        val uy0 = cos(theta0)
        val uz0 = sin(theta0) * sin(phi0)

        if (!params.customElements.isNullOrEmpty()) {
            return params.customElements.map { el ->
                val steerPhase = -TWO_PI * (el.xLambda * ux0 + el.yLambda * uy0 + el.zLambda * uz0)
                el.copy(phaseRad = (el.phaseRad + steerPhase).toFloat())
            }
        }

        val d = params.spacingLambda.coerceIn(0.15f, 2.0f).toDouble()
        return when (params.preset) {
            ArrayPreset.PA_4X4_5G8 -> buildPlanarArray(4, d, params.windowFunction, ux0, uy0, uz0)
            ArrayPreset.PA_8X8_28G -> buildPlanarArray(8, d, params.windowFunction, ux0, uy0, uz0)
            ArrayPreset.HALF_WAVE_DIPOLE -> listOf(
                AntennaElement(0f, 0f, 0f, 1f, 0f)
            )
            ArrayPreset.YAGI_4EL -> listOf(
                // Classic 4-element Yagi-Uda along +X: reflector, driven, director 1, director 2
                AntennaElement(-0.22f, 0f, 0f, 0.72f, (145.0 * DEG_TO_RAD).toFloat()),
                AntennaElement(0.00f, 0f, 0f, 1.00f, 0f),
                AntennaElement(0.20f, 0f, 0f, 0.78f, (-95.0 * DEG_TO_RAD).toFloat()),
                AntennaElement(0.42f, 0f, 0f, 0.62f, (-185.0 * DEG_TO_RAD).toFloat()),
            )
            ArrayPreset.UCA_8EL -> {
                val n = 8
                val radius = (n * d) / TWO_PI
                val weights = compute1DWeights(n, params.windowFunction)
                List(n) { k ->
                    val alpha = TWO_PI * k / n
                    val x = radius * cos(alpha)
                    val z = radius * sin(alpha)
                    val phase = -TWO_PI * (x * ux0 + z * uz0)
                    AntennaElement(
                        xLambda = x.toFloat(),
                        yLambda = 0f,
                        zLambda = z.toFloat(),
                        amplitude = weights[k].toFloat(),
                        phaseRad = phase.toFloat(),
                    )
                }
            }
            ArrayPreset.TWO_SOURCE_GRATING -> {
                val n = 4
                val weights = compute1DWeights(n, params.windowFunction)
                val half = (n - 1) * 0.5
                List(n) { i ->
                    val x = (i - half) * d
                    val phase = -TWO_PI * (x * ux0)
                    AntennaElement(
                        xLambda = x.toFloat(),
                        yLambda = 0f,
                        zLambda = 0f,
                        amplitude = weights[i].toFloat(),
                        phaseRad = phase.toFloat(),
                    )
                }
            }
        }
    }

    private fun buildPlanarArray(
        n: Int,
        d: Double,
        window: WindowFunction,
        ux0: Double,
        uy0: Double,
        uz0: Double,
    ): List<AntennaElement> {
        val w1d = compute1DWeights(n, window)
        val half = (n - 1) * 0.5
        val list = ArrayList<AntennaElement>(n * n)
        for (ix in 0 until n) {
            val x = (ix - half) * d
            for (iz in 0 until n) {
                val z = (iz - half) * d
                val amp = w1d[ix] * w1d[iz]
                val phase = -TWO_PI * (x * ux0 + 0.0 * uy0 + z * uz0)
                list.add(
                    AntennaElement(
                        xLambda = x.toFloat(),
                        yLambda = 0f,
                        zLambda = z.toFloat(),
                        amplitude = amp.toFloat(),
                        phaseRad = phase.toFloat(),
                    )
                )
            }
        }
        return list
    }

    /**
     * Exact 1D tapering window weights normalized to max = 1.0.
     * Supports Uniform, Hamming, Binomial (Pascal), and Dolph-Chebyshev (-25 dB sidelobe ratio).
     */
    internal fun compute1DWeights(n: Int, window: WindowFunction): DoubleArray {
        if (n <= 1) return doubleArrayOf(1.0)
        val raw = when (window) {
            WindowFunction.UNIFORM -> DoubleArray(n) { 1.0 }
            WindowFunction.HAMMING -> DoubleArray(n) { i ->
                0.54 - 0.46 * cos(TWO_PI * i / (n - 1))
            }
            WindowFunction.BINOMIAL -> {
                val arr = DoubleArray(n)
                var c = 1.0
                for (i in 0 until n) {
                    arr[i] = c
                    c = c * (n - 1 - i) / (i + 1)
                }
                arr
            }
            WindowFunction.CHEBYSHEV -> computeDolphChebyshevWeights(n, sidelobeDb = 25.0)
        }
        val maxVal = raw.maxOrNull()?.takeIf { it > EPS } ?: 1.0
        for (i in raw.indices) raw[i] /= maxVal
        return raw
    }

    /**
     * Exact Dolph-Chebyshev window via inverse DFT of T_{N-1}(x0 * cos(pi*k/N)).
     * Produces genuine equal-ripple sidelobes at -sidelobeDb for arbitrary N >= 2.
     */
    private fun computeDolphChebyshevWeights(n: Int, sidelobeDb: Double): DoubleArray {
        val m = n - 1
        val r = 10.0.pow(sidelobeDb / 20.0)
        val x0 = cosh(acosh(r) / m)

        val freqSamples = DoubleArray(n) { k ->
            val arg = x0 * cos(PI * k / n)
            chebyshevT(m, arg)
        }

        val w = DoubleArray(n)
        for (idx in 0 until n) {
            var sum = 0.0
            for (k in 0 until n) {
                val angle = TWO_PI * k * (idx - m * 0.5) / n
                sum += freqSamples[k] * cos(angle)
            }
            w[idx] = abs(sum)
        }
        return w
    }

    private fun acosh(x: Double): Double {
        val clamped = max(x, 1.0)
        return ln(clamped + sqrt(clamped * clamped - 1.0))
    }

    private fun chebyshevT(degree: Int, x: Double): Double {
        return when {
            abs(x) <= 1.0 -> cos(degree * acos(x.coerceIn(-1.0, 1.0)))
            x > 1.0 -> cosh(degree * acosh(x))
            else -> {
                val sign = if (degree % 2 == 0) 1.0 else -1.0
                sign * cosh(degree * acosh(-x))
            }
        }
    }

    private class Field(params: SimulationParams) {
        val elements = buildElements(params)
        val kind = resolveElementPattern(params)
        val planar = when {
            params.customElements != null -> null
            params.preset == ArrayPreset.PA_4X4_5G8 -> PlanarFactor(4, elements)
            params.preset == ArrayPreset.PA_8X8_28G -> PlanarFactor(8, elements)
            else -> null
        }

        fun factor(ux: Double, uy: Double, uz: Double): Double =
            planar?.magnitude(ux, uz) ?: directFactor(ux, uy, uz, elements)

        fun magnitude(ux: Double, uy: Double, uz: Double, theta: Double): Double =
            factor(ux, uy, uz) * elementFactor(kind, uy, theta)
    }

    // Opposite elements are conjugates. Each mirrored quartet contributes
    // 4 a cos(X + (p+q)/2) cos(Z + (p-q)/2), p,q being the stored phases at ±z.
    private class PlanarFactor(n: Int, elements: List<AntennaElement>) {
        private val half = n / 2
        private val k = DoubleArray(half)
        private val weight = DoubleArray(half)
        private val phaseX = DoubleArray(half)
        private val phaseZ = DoubleArray(half)
        private val cx = DoubleArray(half)
        private val cz = DoubleArray(half)
        private val sx = DoubleArray(half)
        private val sz = DoubleArray(half)
        private val correction = DoubleArray(4 * half * half)
        private val needsCorrection: Boolean

        init {
            fun at(i: Int, j: Int) = elements[(half + i) * n + half + j]
            for (i in 0 until half) {
                k[i] = TWO_PI * at(i, 0).xLambda
                weight[i] = at(i, 0).amplitude.toDouble()
                val p = at(i, i).phaseRad.toDouble()
                val q = at(i, -1 - i).phaseRad.toDouble()
                phaseX[i] = (p + q) * 0.5
                phaseZ[i] = (p - q) * 0.5
            }
            // Float rounding breaks exact separability near nulls. Precompute the residual
            // in the same axial cos/sin basis, without any per-pair trig during sampling.
            var index = 0
            for (i in 0 until half) {
                for (j in 0 until half) {
                    val a = at(i, j).amplitude.toDouble()
                    val p = at(i, j).phaseRad.toDouble()
                    val q = at(i, -1 - j).phaseRad.toDouble()
                    val dx = (p + q) * 0.5 - phaseX[i]
                    val dz = (p - q) * 0.5 - phaseZ[j]
                    correction[index++] = a * cos(dx) * cos(dz) - weight[i] * weight[j]
                    correction[index++] = -a * cos(dx) * sin(dz)
                    correction[index++] = -a * sin(dx) * cos(dz)
                    correction[index++] = a * sin(dx) * sin(dz)
                }
            }
            needsCorrection = correction.any { it != 0.0 }
        }

        fun magnitude(ux: Double, uz: Double): Double {
            var x = 0.0
            var z = 0.0
            for (i in 0 until half) {
                val ax = k[i] * ux + phaseX[i]
                val az = k[i] * uz + phaseZ[i]
                cx[i] = cos(ax)
                cz[i] = cos(az)
                x += weight[i] * cx[i]
                z += weight[i] * cz[i]
                if (needsCorrection) {
                    sx[i] = sin(ax)
                    sz[i] = sin(az)
                }
            }
            var sum = x * z
            if (needsCorrection) {
                var index = 0
                for (i in 0 until half) {
                    for (j in 0 until half) {
                        sum += cx[i] * (correction[index++] * cz[j] + correction[index++] * sz[j]) +
                            sx[i] * (correction[index++] * cz[j] + correction[index++] * sz[j])
                    }
                }
            }
            return 4.0 * abs(sum)
        }
    }

    private fun directFactor(
        ux: Double,
        uy: Double,
        uz: Double,
        elements: List<AntennaElement>,
    ): Double {
        // 1. Complex Array Factor AF(u) = sum w_n * exp(j * (2*pi*(r_n . u) + phase_n))
        var re = 0.0
        var im = 0.0
        for (i in elements.indices) {
            val el = elements[i]
            val arg = TWO_PI * (el.xLambda * ux + el.yLambda * uy + el.zLambda * uz) + el.phaseRad
            re += el.amplitude * cos(arg)
            im += el.amplitude * sin(arg)
        }
        return hypot(re, im)
    }

    private fun elementFactor(patternKind: ElementPatternKind, uy: Double, theta: Double): Double {
        return when (patternKind) {
            ElementPatternKind.VERTICAL_HALF_WAVE_DIPOLE -> {
                val s = sin(theta)
                if (abs(s) < 1e-4) 0.0 else abs(cos(0.5 * PI * cos(theta)) / s)
            }
            ElementPatternKind.PATCH_UPPER_HEMI -> {
                if (uy > 0.0) uy.pow(0.85) else 0.08 * abs(uy)
            }
            ElementPatternKind.ISOTROPIC_MILD_VERTICAL -> {
                0.35 + 0.65 * abs(sin(theta)).pow(0.35)
            }
            ElementPatternKind.YAGI_DIPOLE -> {
                // Vertical dipole elements spaced along +X: full radiation in XZ plane
                val s = sin(theta)
                if (abs(s) < 1e-4) 0.0 else abs(cos(0.5 * PI * cos(theta)) / s)
            }
        }
    }

    /**
     * Exact reciprocal-lattice visible-space grating lobe detector.
     * - 2D square planar arrays (4x4, 8x8): checks if any non-zero order (m,n)!=(0,0) satisfies
     *   hypot(u0 + m/d, v0 + n/d) <= 0.995 in visible direction-cosine space.
     * - 1D linear x-axis array (TWO_SOURCE_GRATING): checks m!=0 along u = u0 + m/d.
     */
    private fun detectGratingLobe(
        params: SimulationParams,
        theta0SignedRad: Double,
        phi0Rad: Double,
    ): Boolean {
        if (params.customElements != null) return false
        val d = params.spacingLambda.coerceIn(0.15f, 2f).toDouble()
        val u0 = sin(theta0SignedRad) * cos(phi0Rad)
        val v0 = sin(theta0SignedRad) * sin(phi0Rad)
        return when (params.preset) {
            ArrayPreset.PA_4X4_5G8, ArrayPreset.PA_8X8_28G -> {
                var minOrderRadius = Double.POSITIVE_INFINITY
                for (m in -2..2) {
                    for (n in -2..2) {
                        if (m == 0 && n == 0) continue
                        val r = hypot(u0 + m / d, v0 + n / d)
                        if (r < minOrderRadius) minOrderRadius = r
                    }
                }
                minOrderRadius <= 0.995
            }
            // A line array constrains only u. The duplicate beam can appear at v = 0.
            ArrayPreset.TWO_SOURCE_GRATING -> (1.0 / d - abs(u0)) <= 0.995
            else -> false
        }
    }

    private fun sampleEPlaneCut(
        params: SimulationParams,
        cutPhiRad: Double,
        peakUx: Double,
        peakUy: Double,
        peakUz: Double,
        field: Field,
        normDenom: Double,
    ): List<PolarSample> {
        if (field.kind != ElementPatternKind.PATCH_UPPER_HEMI) {
            val cosP = cos(cutPhiRad)
            val sinP = sin(cutPhiRad)
            return List(360) { deg ->
                // Angle 0 deg = +Y (zenith); angle sweeps full 360 in vertical plane containing phi0
                val a = deg * DEG_TO_RAD
                val uy = cos(a)
                val horiz = sin(a)
                val ux = horiz * cosP
                val uz = horiz * sinP
                val theta = acos(uy.coerceIn(-1.0, 1.0))
                val lin = (field.magnitude(ux, uy, uz, theta) / normDenom)
                    .coerceIn(0.0, 1.0)
                val db = (20.0 * log10(max(lin, 1e-4))).toFloat().coerceIn(-45f, 0f)
                PolarSample(deg.toFloat(), lin.toFloat(), db)
            }
        }
        // Steered principal E-plane: passes through main beam peak p and elevation meridian
        val (eE, _) = buildPrincipalCutBasis(cutPhiRad, peakUx, peakUy, peakUz)
        val steerOffsetDeg = params.steerThetaDeg.toDouble()
        return List(360) { deg ->
            val alpha = (deg - steerOffsetDeg) * DEG_TO_RAD
            val ca = cos(alpha)
            val sa = sin(alpha)
            val ux = ca * peakUx + sa * eE[0]
            val uy = ca * peakUy + sa * eE[1]
            val uz = ca * peakUz + sa * eE[2]
            val theta = acos(uy.coerceIn(-1.0, 1.0))
            val lin = (field.magnitude(ux, uy, uz, theta) / normDenom)
                .coerceIn(0.0, 1.0)
            val db = (20.0 * log10(max(lin, 1e-4))).toFloat().coerceIn(-45f, 0f)
            PolarSample(deg.toFloat(), lin.toFloat(), db)
        }
    }

    private fun sampleHPlaneCut(
        cutPhiRad: Double,
        peakUx: Double,
        peakUy: Double,
        peakUz: Double,
        field: Field,
        normDenom: Double,
    ): List<PolarSample> {
        // For dipole/Yagi/UCA, H-plane is the horizontal XZ plane (theta = 90 deg)
        if (field.kind != ElementPatternKind.PATCH_UPPER_HEMI) {
            return List(360) { deg ->
                val phi = deg * DEG_TO_RAD
                val ux = cos(phi)
                val uz = sin(phi)
                val lin = (field.magnitude(ux, 0.0, uz, 0.5 * PI) / normDenom)
                    .coerceIn(0.0, 1.0)
                val db = (20.0 * log10(max(lin, 1e-4))).toFloat().coerceIn(-45f, 0f)
                PolarSample(deg.toFloat(), lin.toFloat(), db)
            }
        }
        // Steered principal H-plane: strictly orthogonal to E-plane AND passes directly through peak p
        val (_, eH) = buildPrincipalCutBasis(cutPhiRad, peakUx, peakUy, peakUz)
        return List(360) { deg ->
            val alpha = deg * DEG_TO_RAD
            val ca = cos(alpha)
            val sa = sin(alpha)
            val ux = ca * peakUx + sa * eH[0]
            val uy = ca * peakUy + sa * eH[1]
            val uz = ca * peakUz + sa * eH[2]
            val theta = acos(uy.coerceIn(-1.0, 1.0))
            val lin = (field.magnitude(ux, uy, uz, theta) / normDenom)
                .coerceIn(0.0, 1.0)
            val db = (20.0 * log10(max(lin, 1e-4))).toFloat().coerceIn(-45f, 0f)
            PolarSample(deg.toFloat(), lin.toFloat(), db)
        }
    }

    /**
     * Constructs orthonormal tangent vectors (eE, eH) at the actual main-beam peak p=(px,py,pz)
     * so BOTH principal polar cuts pass directly through the steered main beam.
     */
    internal fun buildPrincipalCutBasis(
        cutPhiRad: Double,
        px: Double,
        py: Double,
        pz: Double,
    ): Pair<DoubleArray, DoubleArray> {
        val refHx = -sin(cutPhiRad)
        val refHy = 0.0
        val refHz = cos(cutPhiRad)
        val dot = refHx * px + refHy * py + refHz * pz
        var hx = refHx - dot * px
        var hy = refHy - dot * py
        var hz = refHz - dot * pz
        var hLen = sqrt(hx * hx + hy * hy + hz * hz)
        if (hLen < 1e-6) {
            hx = -pz
            hy = 0.0
            hz = px
            hLen = sqrt(hx * hx + hz * hz).coerceAtLeast(1e-6)
        }
        hx /= hLen; hy /= hLen; hz /= hLen

        var ex = hy * pz - hz * py
        var ey = hz * px - hx * pz
        var ez = hx * py - hy * px
        val eLen = sqrt(ex * ex + ey * ey + ez * ez).coerceAtLeast(1e-6)
        ex /= eLen; ey /= eLen; ez /= eLen
        return doubleArrayOf(ex, ey, ez) to doubleArrayOf(hx, hy, hz)
    }

    private fun computeHpbwDeg(cut: List<PolarSample>): Float {
        if (cut.isEmpty()) return 0f
        var peakIdx = 0
        var peakDb = -100f
        for (i in cut.indices) {
            if (cut[i].relativeDb > peakDb) {
                peakDb = cut[i].relativeDb
                peakIdx = i
            }
        }
        val threshold = peakDb - 3.01f
        val n = cut.size
        var leftSteps = 0
        while (leftSteps < n / 2 && cut[(peakIdx - leftSteps + n) % n].relativeDb >= threshold) {
            leftSteps++
        }
        var rightSteps = 0
        while (rightSteps < n / 2 && cut[(peakIdx + rightSteps) % n].relativeDb >= threshold) {
            rightSteps++
        }
        return (leftSteps + rightSteps).toFloat().coerceIn(2f, 360f)
    }

    private fun computeMainLobeExclusionRad(
        kind: ElementPatternKind,
        hpbwE: Float,
        hpbwH: Float,
    ): Double {
        if (kind == ElementPatternKind.VERTICAL_HALF_WAVE_DIPOLE) return 1.2
        val bw = max(hpbwE, hpbwH).coerceIn(8f, 70f)
        // First null lies approximately at 1.25 * HPBW from peak
        return (bw * 1.25 * DEG_TO_RAD).coerceIn(0.18, 1.05)
    }

    /**
     * Generates a 25-point Smith Chart trajectory around center frequency f0,
     * incorporating realistic phased-array scan-angle impedance drift (1 / cos(theta0))
     * and mutual coupling perturbation at tight or grating spacing.
     */
    private fun buildSmithCurve(params: SimulationParams, hasGratingLobe: Boolean): List<SmithPoint> {
        val theta0Rad = abs(params.steerThetaDeg) * DEG_TO_RAD
        val scanPenalty = if (params.preset.supportsSteering || params.customElements != null) {
            val cosT = cos(theta0Rad).coerceAtLeast(0.35)
            (1.0 / cosT - 1.0) * 0.42
        } else {
            0.0
        }
        val spacingPenalty = when {
            params.spacingLambda < 0.35f -> (0.35 - params.spacingLambda) * 1.15
            hasGratingLobe -> 0.24
            else -> 0.0
        }
        val qFactor = when (params.preset) {
            ArrayPreset.PA_8X8_28G -> 6.5
            ArrayPreset.PA_4X4_5G8 -> 5.2
            ArrayPreset.YAGI_4EL -> 7.0
            else -> 4.2
        }

        // Normalized active input resistance & reactance shift at f0
        val r0 = (1.02 + scanPenalty * 0.9 + spacingPenalty * 0.85).coerceIn(0.45, 3.2)
        val x0 = (0.06 + scanPenalty * 0.75 + spacingPenalty * 0.65)

        val count = 25
        return List(count) { idx ->
            val df = -0.12 + 0.24 * (idx / (count - 1.0)) // -12% .. +12% frequency sweep
            val r = (r0 / (1.0 + (df * qFactor * 0.55).pow(2))).coerceAtLeast(0.15)
            val x = x0 + 2.0 * qFactor * df

            // Complex reflection coefficient Gamma = (Z - 1) / (Z + 1)
            val numRe = r - 1.0
            val numIm = x
            val denRe = r + 1.0
            val denIm = x
            val denMagSq = max(denRe * denRe + denIm * denIm, EPS)
            val gRe = ((numRe * denRe + numIm * denIm) / denMagSq).coerceIn(-0.98, 0.98)
            val gIm = ((numIm * denRe - numRe * denIm) / denMagSq).coerceIn(-0.98, 0.98)
            val gammaMag = hypot(gRe, gIm).coerceIn(0.005, 0.96)
            val vswr = ((1.0 + gammaMag) / (1.0 - gammaMag)).toFloat().coerceIn(1.01f, 25f)
            val s11Db = (20.0 * log10(gammaMag)).toFloat().coerceIn(-40f, -0.2f)

            SmithPoint(
                freqOffsetRatio = df.toFloat(),
                gammaReal = gRe.toFloat(),
                gammaImag = gIm.toFloat(),
                vswr = vswr,
                s11Db = s11Db,
            )
        }
    }

    internal fun lobeRadius(
        normalizedLinear: Float,
        relativeDb: Float,
        scaleMode: ScaleMode,
        dynamicRangeDb: Float,
        maxRadiusMeters: Float,
    ): Float {
        val norm = when (scaleMode) {
            ScaleMode.LOG_DB -> {
                val dynRange = dynamicRangeDb.coerceIn(15f, 45f)
                ((relativeDb + dynRange) / dynRange).coerceIn(0f, 1f)
            }
            ScaleMode.LINEAR_POWER -> normalizedLinear.coerceIn(0f, 1f)
        }
        return lobeRadius(norm, maxRadiusMeters)
    }

    // The mesh keeps dB in Double until its shared UV/color/radius weight is known.
    private fun lobeRadius(norm: Float, maxRadiusMeters: Float): Float =
        MIN_LOBE_RADIUS_METERS + norm * (maxRadiusMeters - MIN_LOBE_RADIUS_METERS)

    private fun buildLobeMesh(
        rows: Int,
        cols: Int,
        fieldMag: DoubleArray,
        normDenom: Double,
        dirX: DoubleArray,
        dirY: DoubleArray,
        dirZ: DoubleArray,
        params: SimulationParams,
        maxRadiusMeters: Float,
        peakUx: Float,
        peakUy: Float,
        peakUz: Float,
    ): LobeMeshData {
        val vertexCount = rows * cols
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)
        val colors = FloatArray(vertexCount * 4)

        val dynRange = params.dynamicRangeDb.coerceIn(15f, 45f)

        // 1. Vertex Positions, UVs & Thermal Colors
        for (i in 0 until rows) {
            for (j in 0 until cols) {
                val idx = i * cols + j
                val lin = (fieldMag[idx] / normDenom).coerceIn(0.0, 1.0)
                val norm = when (params.scaleMode) {
                    ScaleMode.LOG_DB -> {
                        val db = 20.0 * log10(max(lin, 1e-4))
                        ((db + dynRange) / dynRange).toFloat().coerceIn(0f, 1f)
                    }
                    ScaleMode.LINEAR_POWER -> lin.toFloat()
                }

                val r = lobeRadius(norm, maxRadiusMeters)
                val p3 = idx * 3
                positions[p3] = (r * dirX[idx]).toFloat()
                positions[p3 + 1] = (r * dirY[idx]).toFloat()
                positions[p3 + 2] = (r * dirZ[idx]).toFloat()

                val uv2 = idx * 2
                // Address texel centers, including the two endpoints, with no wrap at the peak.
                uvs[uv2] = (norm * 255f + 0.5f) / 256f
                uvs[uv2 + 1] = 0.5f

                writeThermalColor(norm, colors, idx * 4)
            }
        }

        // 2. Triangle Indices (CCW outward winding)
        val thetaSteps = rows - 1
        val phiSteps = cols - 1
        val triangleCount = thetaSteps * phiSteps * 2
        val indices = IntArray(triangleCount * 3)
        var tCursor = 0
        for (i in 0 until thetaSteps) {
            for (j in 0 until phiSteps) {
                val a = i * cols + j
                val b = (i + 1) * cols + j
                val c = (i + 1) * cols + (j + 1)
                val d = i * cols + (j + 1)

                indices[tCursor++] = a
                indices[tCursor++] = d
                indices[tCursor++] = b

                indices[tCursor++] = b
                indices[tCursor++] = d
                indices[tCursor++] = c
            }
        }

        // 3. Smooth Outward Unit Normals via Accumulated Face Normals (Pole-Safe, Zero NaN)
        val nxAcc = FloatArray(vertexCount)
        val nyAcc = FloatArray(vertexCount)
        val nzAcc = FloatArray(vertexCount)

        for (t in 0 until triangleCount) {
            val i0 = indices[t * 3]
            val i1 = indices[t * 3 + 1]
            val i2 = indices[t * 3 + 2]

            val x0 = positions[i0 * 3]; val y0 = positions[i0 * 3 + 1]; val z0 = positions[i0 * 3 + 2]
            val x1 = positions[i1 * 3]; val y1 = positions[i1 * 3 + 1]; val z1 = positions[i1 * 3 + 2]
            val x2 = positions[i2 * 3]; val y2 = positions[i2 * 3 + 1]; val z2 = positions[i2 * 3 + 2]

            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0

            val fnx = e1y * e2z - e1z * e2y
            val fny = e1z * e2x - e1x * e2z
            val fnz = e1x * e2y - e1y * e2x

            nxAcc[i0] += fnx; nyAcc[i0] += fny; nzAcc[i0] += fnz
            nxAcc[i1] += fnx; nyAcc[i1] += fny; nzAcc[i1] += fnz
            nxAcc[i2] += fnx; nyAcc[i2] += fny; nzAcc[i2] += fnz
        }

        // Weld seam normals across phi = 0 and phi = 2*pi
        for (i in 0 until rows) {
            val first = i * cols
            val last = i * cols + (cols - 1)
            val sx = nxAcc[first] + nxAcc[last]
            val sy = nyAcc[first] + nyAcc[last]
            val sz = nzAcc[first] + nzAcc[last]
            nxAcc[first] = sx; nyAcc[first] = sy; nzAcc[first] = sz
            nxAcc[last] = sx; nyAcc[last] = sy; nzAcc[last] = sz
        }

        for (idx in 0 until vertexCount) {
            var nx = nxAcc[idx]
            var ny = nyAcc[idx]
            var nz = nzAcc[idx]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-6f || !len.isFinite()) {
                // Fallback cleanly to radial outward direction at poles/nulls
                nx = dirX[idx].toFloat()
                ny = dirY[idx].toFloat()
                nz = dirZ[idx].toFloat()
                val rLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= rLen; ny /= rLen; nz /= rLen
            } else {
                nx /= len; ny /= len; nz /= len
            }
            normals[idx * 3] = nx
            normals[idx * 3 + 1] = ny
            normals[idx * 3 + 2] = nz
        }

        return LobeMeshData(
            positions = positions,
            normals = normals,
            uvs = uvs,
            colors = colors,
            triangleIndices = indices,
            vertexCount = vertexCount,
            triangleCount = triangleCount,
            maxRadiusMeters = maxRadiusMeters,
            mainBeamDirX = peakUx,
            mainBeamDirY = peakUy,
            mainBeamDirZ = peakUz,
            columns = cols,
        )
    }
}
