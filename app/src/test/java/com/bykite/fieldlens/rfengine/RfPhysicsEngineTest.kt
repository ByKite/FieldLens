package com.bykite.fieldlens.rfengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class RfPhysicsEngineTest {

    @Test
    fun visibleOrdersIncludeGrazingIncidence() {
        for (preset in listOf(ArrayPreset.PA_4X4_5G8, ArrayPreset.PA_8X8_28G, ArrayPreset.TWO_SOURCE_GRATING)) {
            fun visible(d: Float, theta: Float = 0f, phi: Float = 0f) =
                RfPhysicsEngine.simulate(SimulationParams(preset, spacingLambda = d,
                    steerThetaDeg = theta, steerPhiDeg = phi)).metrics.hasGratingLobe
            assertTrue(visible(0.97f, 2f))
            assertTrue(visible(1f))
            assertTrue(RfPhysicsEngine.simulate(SimulationParams(preset, spacingLambda = 1f)).metrics.gratingAtHorizon)
            assertFalse(RfPhysicsEngine.simulate(SimulationParams(preset, spacingLambda = 1.01f)).metrics.gratingAtHorizon)
            assertFalse(visible(Math.nextDown(1f)))
            if (preset != ArrayPreset.TWO_SOURCE_GRATING) {
                assertTrue(visible(0.65278f, -36f, 20f))
                assertFalse(visible(0.65277f, 36f, 20f))
            }
        }
    }

    @Test
    fun workbenchResolvesNearEqualPeaksBeforeChoosingTheCut() {
        val p = SimulationParams(spacingLambda = 0.90f, steerThetaDeg = 36f, steerPhiDeg = 20f)
        for ((window, width) in listOf(WindowFunction.UNIFORM to 17.43f, WindowFunction.CHEBYSHEV to 20.46f)) {
            val result = RfPhysicsEngine.simulate(p.copy(windowFunction = window))
            assertTrue("Wrong side: ${result.mesh.mainBeamDirX}", result.mesh.mainBeamDirX > 0.5f)
            assertEquals(width, result.metrics.hpbwEPlaneDeg, 0.06f)
        }
    }

    @Test
    fun gratingPresetMatchesConsoleLabel() {
        assertEquals("宽距线阵", ArrayPreset.TWO_SOURCE_GRATING.shortTitle)
    }

    @Test
    fun allDiagnosticNumbersUseDecimalPointsUnderGermanLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val result = RfPhysicsEngine.simulate(SimulationParams())
            val healthy = result.metrics.copy(hasGratingLobe = false, peakSidelobeDb = -21.5f, activeVswr = 1.25f)
            val cases = mapOf(
                "grating_lobe" to result.copy(metrics = healthy.copy(hasGratingLobe = true)),
                "high_sidelobe" to result.copy(metrics = healthy.copy(peakSidelobeDb = -12.5f)),
                "large_scan_angle" to result.copy(params = result.params.copy(steerThetaDeg = 55f), metrics = healthy),
                "vswr_mismatch" to result.copy(metrics = healthy.copy(activeVswr = 2.35f)),
                "rf_healthy" to result.copy(metrics = healthy),
            )
            for ((id, input) in cases) {
                val card = RfAdvisorEngine.diagnose(input).single()
                assertEquals(id, card.id)
                val text = listOfNotNull(card.titleZh, card.explanationZh, card.actionLabelZh).joinToString()
                assertFalse(text, Regex("""\d,\d""").containsMatchIn(text))
                assertTrue(text, Regex("""\d\.\d""").containsMatchIn(text))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun halfWaveDipoleMatchesTheoreticalDirectivity() {
        val result = RfPhysicsEngine.simulate(
            SimulationParams(preset = ArrayPreset.HALF_WAVE_DIPOLE)
        )
        // Classical half-wave dipole theoretical directivity = 2.15 dBi
        assertTrue(
            "Expected dipole D0 near 2.15 dBi, got ${result.metrics.directivityDbi}",
            result.metrics.directivityDbi in 1.80f..2.50f
        )
        assertEquals(360f, result.metrics.hpbwHPlaneDeg, 0.01f)
        assertFalse(result.metrics.hasGratingLobe)
    }

    @Test
    fun uniform4x4BroadsideHasExpectedDirectivityAndSidelobe() {
        val result = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_4X4_5G8,
                spacingLambda = 0.50f,
                steerThetaDeg = 0f,
                steerPhiDeg = 0f,
                windowFunction = WindowFunction.UNIFORM,
            )
        )
        assertEquals(16, result.metrics.elementCount)
        assertTrue(
            "Expected 4x4 broadside D0 >= 14 dBi, got ${result.metrics.directivityDbi}",
            result.metrics.directivityDbi >= 14.0f
        )
        // Uniform planar array theoretical first SLL is ~ -13.2 dB (patch element factor adds slight taper)
        assertTrue(
            "Expected 4x4 uniform SLL in [-17, -10] dB, got ${result.metrics.peakSidelobeDb}",
            result.metrics.peakSidelobeDb in -17.0f..-10.0f
        )
        assertFalse(result.metrics.hasGratingLobe)
    }

    @Test
    fun chebyshevTaperingSuppressesSidelobesOn4x4And8x8() {
        val pa4Uniform = RfPhysicsEngine.simulate(
            SimulationParams(preset = ArrayPreset.PA_4X4_5G8, windowFunction = WindowFunction.UNIFORM)
        )
        val pa4Cheb = RfPhysicsEngine.simulate(
            SimulationParams(preset = ArrayPreset.PA_4X4_5G8, windowFunction = WindowFunction.CHEBYSHEV)
        )
        assertTrue(
            "Chebyshev SLL (${pa4Cheb.metrics.peakSidelobeDb}) should be significantly lower than Uniform (${pa4Uniform.metrics.peakSidelobeDb})",
            pa4Cheb.metrics.peakSidelobeDb < pa4Uniform.metrics.peakSidelobeDb - 5.0f
        )

        val pa8Cheb = RfPhysicsEngine.simulate(
            SimulationParams(preset = ArrayPreset.PA_8X8_28G, windowFunction = WindowFunction.CHEBYSHEV)
        )
        assertTrue(
            "Expected 8x8 Chebyshev SLL <= -21 dB, got ${pa8Cheb.metrics.peakSidelobeDb}",
            pa8Cheb.metrics.peakSidelobeDb <= -21.0f
        )
    }

    @Test
    fun gratingLobeDetectedAndEliminatedBySpacingFix() {
        val bad = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.TWO_SOURCE_GRATING,
                spacingLambda = 1.25f,
                steerThetaDeg = 25f,
            )
        )
        assertTrue("Expected grating lobe at d=1.25 lambda", bad.metrics.hasGratingLobe)

        val diags = RfAdvisorEngine.diagnose(bad)
        val gratingDiag = diags.firstOrNull { it.id == "grating_lobe" }
        assertTrue("Expected grating_lobe diagnostic", gratingDiag != null)

        val fixedParams = gratingDiag!!.fixParams!!.invoke(bad.params)
        val fixed = RfPhysicsEngine.simulate(fixedParams)
        assertFalse("Expected grating lobe cleared after 1-click fix", fixed.metrics.hasGratingLobe)
    }

    @Test
    fun linearArrayOnlyConstrainsTheScanProjectionOntoItsAxis() {
        val p = SimulationParams(preset = ArrayPreset.TWO_SOURCE_GRATING,
            spacingLambda = 0.75f, steerThetaDeg = 60f, steerPhiDeg = 60f)
        // u = 0.433: the first replica lies at u = -0.900, visible outside the steering plane.
        assertTrue(RfPhysicsEngine.simulate(p).metrics.hasGratingLobe)
        assertFalse(RfPhysicsEngine.simulate(p.copy(steerPhiDeg = 90f)).metrics.hasGratingLobe)
        assertFalse(RfPhysicsEngine.simulate(p.copy(preset = ArrayPreset.PA_4X4_5G8,
            steerPhiDeg = 45f, spacingLambda = 0.67f)).metrics.hasGratingLobe)
    }

    @Test
    fun fourByFourLabSeparatesSpacingAndTaperAtFixedSteering() {
        val baseline = SimulationParams(steerThetaDeg = 18f, steerPhiDeg = 25f)
        val wide = RfPhysicsEngine.simulate(baseline.copy(spacingLambda = 1.20f))
        val alerts = RfAdvisorEngine.diagnose(wide)
        assertTrue(wide.metrics.hasGratingLobe)
        assertFalse(alerts.any { it.id == "high_sidelobe" })
        val fixed = RfPhysicsEngine.simulate(alerts.first().fixParams!!(wide.params))
        assertEquals(baseline, fixed.params)
        assertFalse(fixed.metrics.hasGratingLobe)
        assertTrue(RfAdvisorEngine.compare(wide, fixed)!!.contains("栅瓣消除"))
        val taper = RfAdvisorEngine.diagnose(fixed).first()
        val weighted = RfPhysicsEngine.simulate(taper.fixParams!!(fixed.params))
        assertEquals(baseline.copy(windowFunction = WindowFunction.CHEBYSHEV), weighted.params)
        assertTrue(weighted.metrics.peakSidelobeDb < fixed.metrics.peakSidelobeDb - 8f)
        assertTrue(weighted.metrics.hpbwEPlaneDeg > fixed.metrics.hpbwEPlaneDeg)
        assertTrue(RfAdvisorEngine.compare(fixed, weighted)!!.contains("HPBW"))
        assertEquals(null, RfAdvisorEngine.compare(wide, weighted))
    }

    @Test
    fun beamSteeringTracksRequestedDirection() {
        val targetTheta = 30.0 * PI / 180.0
        val targetPhi = 45.0 * PI / 180.0
        val res = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_8X8_28G,
                spacingLambda = 0.50f,
                steerThetaDeg = 30f,
                steerPhiDeg = 45f,
            )
        )
        val expectedX = sin(targetTheta) * cos(targetPhi)
        val expectedY = cos(targetTheta)
        val expectedZ = sin(targetTheta) * sin(targetPhi)
        val dot = res.mesh.mainBeamDirX * expectedX +
            res.mesh.mainBeamDirY * expectedY +
            res.mesh.mainBeamDirZ * expectedZ
        assertTrue("Expected steered beam aligned with target (dot=$dot)", dot > 0.96)
    }

    @Test
    fun allPresetsProduceValidFinitePoleSafeMeshes() {
        val testAngles = listOf(0f, 35f, -55f)
        for (preset in ArrayPreset.entries) {
            for (angle in testAngles) {
                val res = RfPhysicsEngine.simulate(
                    SimulationParams(
                        preset = preset,
                        spacingLambda = preset.defaultSpacingLambda,
                        steerThetaDeg = angle,
                        steerPhiDeg = 30f,
                    )
                )
                val mesh = res.mesh
                assertEquals(mesh.vertexCount * 3, mesh.positions.size)
                assertEquals(mesh.vertexCount * 3, mesh.normals.size)
                assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
                assertEquals(mesh.vertexCount * 4, mesh.colors.size)
                assertEquals(mesh.triangleCount * 3, mesh.triangleIndices.size)

                for (v in mesh.positions) assertTrue("NaN/Inf in positions for $preset", v.isFinite())
                for (u in mesh.uvs) assertTrue("NaN/Inf in uvs for $preset", u.isFinite())
                for (i in 0 until mesh.vertexCount) {
                    val nx = mesh.normals[i * 3]
                    val ny = mesh.normals[i * 3 + 1]
                    val nz = mesh.normals[i * 3 + 2]
                    val len = sqrt(nx * nx + ny * ny + nz * nz)
                    assertTrue("Unit normal violated ($len) for $preset", len in 0.95f..1.05f)
                }
                for (idx in mesh.triangleIndices) {
                    assertTrue("Index OOB ($idx) for $preset", idx in 0 until mesh.vertexCount)
                }
            }
        }
    }

    @Test
    fun guidedChallengesFailInitiallyAndPassWithTargetTuning() {
        val challenges = RfAdvisorEngine.challenges
        assertEquals(3, challenges.size)

        // All 3 challenges must fail at initial params
        for (ch in challenges) {
            val initEval = ch.evaluate(RfPhysicsEngine.simulate(ch.initialParams))
            assertFalse("Challenge ${ch.id} should not pass initially", initEval.passed)
        }

        // Challenge 1 pass
        val c1Pass = challenges[0].evaluate(
            RfPhysicsEngine.simulate(challenges[0].initialParams.copy(spacingLambda = 0.50f))
        )
        assertTrue("Challenge 1 should pass at d=0.50 lambda: ${c1Pass.feedbackZh}", c1Pass.passed)

        // Challenge 2 pass
        val c2Pass = challenges[1].evaluate(
            RfPhysicsEngine.simulate(
                challenges[1].initialParams.copy(
                    steerThetaDeg = 28f,
                    windowFunction = WindowFunction.CHEBYSHEV,
                )
            )
        )
        assertTrue("Challenge 2 should pass with Chebyshev @ 28 deg: ${c2Pass.feedbackZh}", c2Pass.passed)

        // Challenge 3 pass
        val c3Pass = challenges[2].evaluate(
            RfPhysicsEngine.simulate(
                challenges[2].initialParams.copy(
                    spacingLambda = 0.50f,
                    steerThetaDeg = 25f,
                    windowFunction = WindowFunction.CHEBYSHEV,
                )
            )
        )
        assertTrue("Challenge 3 should pass at matched 25 deg Chebyshev: ${c3Pass.feedbackZh}", c3Pass.passed)
    }

    @Test
    fun customJsonRoundTripAndValidation() {
        val sampleParsed = RfAdvisorEngine.parseCustomArrayJson(RfAdvisorEngine.sampleCustomJson)
        assertTrue(sampleParsed.isSuccess)
        val (name, elements) = sampleParsed.getOrThrow()
        assertEquals(6, elements.size)

        val exported = RfAdvisorEngine.exportElementsToJson(name, elements)
        val reparsed = RfAdvisorEngine.parseCustomArrayJson(exported)
        assertTrue(reparsed.isSuccess)
        assertEquals(6, reparsed.getOrThrow().second.size)
        assertTrue(abs(reparsed.getOrThrow().second[0].xLambda - 0.50f) < 0.01f)

        assertTrue(RfAdvisorEngine.parseCustomArrayJson("{invalid json}").isFailure)
    }

    @Test
    fun planar2dGratingLobeExactReciprocalLattice() {
        // Diagonal steer (theta=30, phi=45, d=0.70): nearest reciprocal order radius is ~1.132 > 1 -> NO grating lobe
        val diagonalSafe = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_8X8_28G,
                frequencyGhz = 28.0f,
                spacingLambda = 0.70f,
                steerThetaDeg = 30f,
                steerPhiDeg = 45f,
            )
        )
        assertFalse(
            "Diagonal 2D steer at d=0.70 lambda should NOT false-positive grating lobe",
            diagonalSafe.metrics.hasGratingLobe,
        )

        // Cardinal steer (theta=30, phi=0, d=0.70): order (-1,0) at |0.5 - 1.4286| = 0.9286 < 1 -> TRUE grating lobe
        val cardinalGrating = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_8X8_28G,
                frequencyGhz = 28.0f,
                spacingLambda = 0.70f,
                steerThetaDeg = 30f,
                steerPhiDeg = 0f,
            )
        )
        assertTrue(
            "Cardinal steer at d=0.70 lambda, theta=30 deg MUST detect grating lobe",
            cardinalGrating.metrics.hasGratingLobe,
        )
    }

    @Test
    fun steeredHPlaneCutPassesThroughMainBeam() {
        val steered = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_8X8_28G,
                frequencyGhz = 28.0f,
                spacingLambda = 0.50f,
                steerThetaDeg = 30f,
                steerPhiDeg = 45f,
            )
        )
        val hPeakDb = steered.hPlaneCut.maxOf { it.relativeDb }
        val ePeakDb = steered.ePlaneCut.maxOf { it.relativeDb }
        assertTrue("Steered E-plane cut must hit main beam peak (~0 dB), got $ePeakDb", ePeakDb > -0.5f)
        assertTrue("Steered H-plane cut must hit main beam peak (~0 dB), got $hPeakDb", hPeakDb > -0.5f)
        assertTrue(
            "Steered 8x8 H-plane HPBW should remain narrow (<25 deg), got ${steered.metrics.hpbwHPlaneDeg}",
            steered.metrics.hpbwHPlaneDeg in 6f..25f,
        )
    }

    @Test
    fun challengeOneRejectsPresetSwitchingCheat() {
        val ch1 = RfAdvisorEngine.challenges[0]
        val switchedTo4x4 = RfPhysicsEngine.simulate(
            SimulationParams(
                preset = ArrayPreset.PA_4X4_5G8,
                frequencyGhz = 5.8f,
                spacingLambda = 0.50f,
                steerThetaDeg = 18f,
                steerPhiDeg = 25f,
            )
        )
        val eval = ch1.evaluate(switchedTo4x4)
        assertFalse("Challenge 1 must NOT pass when switched to 4x4 preset", eval.passed)
    }

    @Test
    fun customJsonRoundTripIsLocaleSafe() {
        val prev = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val (_, elements) = RfAdvisorEngine.parseCustomArrayJson(RfAdvisorEngine.sampleCustomJson).getOrThrow()
            val exported = RfAdvisorEngine.exportElementsToJson("DE Locale Array", elements)
            assertFalse("Exported JSON must never contain European decimal commas like 0,500", exported.contains("0,500"))
            val reparsed = RfAdvisorEngine.parseCustomArrayJson(exported)
            assertTrue("JSON exported under de-DE must re-parse cleanly", reparsed.isSuccess)
            assertTrue(abs(reparsed.getOrThrow().second[0].xLambda - 0.50f) < 0.01f)
        } finally {
            java.util.Locale.setDefault(prev)
        }
    }
}
