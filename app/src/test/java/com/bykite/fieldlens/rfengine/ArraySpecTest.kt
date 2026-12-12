package com.bykite.fieldlens.rfengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArraySpecTest {
    @Test
    fun escapedNameAndSmallScientificValuesRoundTrip() {
        val input = """{"name":"A\"B\\C","elements":[{"x":1.2e-5,"z":0,"amp":0.0001,"phaseDeg":42.5}]}"""
        val (name, elements) = ArraySpec.decode(input)
        assertEquals("A\"B\\C", name)
        assertEquals(1.2e-5f, elements.single().xLambda, 0f)
        assertEquals(name to elements, ArraySpec.decode(ArraySpec.encode(name, elements)))
    }

    @Test
    fun globalExcitationScaleAndWholeTurnsLeavePatternUnchanged() {
        fun simulate(amp: String, phase: String): SimulationResult {
            val input = """{"elements":[{"x":0,"z":0,"amp":$amp},{"x":0.5,"z":0,"amp":$amp,"phaseDeg":$phase}]}"""
            val elements = ArraySpec.decode(input).second
            return RfPhysicsEngine.simulate(SimulationParams(customElements = elements))
        }
        val a = simulate("1", "45")
        val b = simulate("1e-12", "360000045")
        assertEquals(a.metrics, b.metrics)
        assertEquals(a.ePlaneCut, b.ePlaneCut)
    }

    @Test
    fun malformedOrPartialArraysFailAtomically() {
        val good = """{"x":0,"z":0}"""
        for (bad in listOf("{}", "null", """{"x":0,"z":0,"amp":"bad"}""",
            """{"x":1e500,"z":0}""", """{"x":1,"x":2,"z":0}""", """{"x":10.0000001,"z":0}""")) {
            val input = """{"elements":[$good,$bad]}"""
            assertTrue(input, RfAdvisorEngine.parseCustomArrayJson(input).isFailure)
        }
        val full = List(128) { good }.joinToString(",")
        assertEquals(128, ArraySpec.decode("""{"elements":[$full]}""").second.size)
        assertTrue(RfAdvisorEngine.parseCustomArrayJson("""{"elements":[$full,$good]}""").isFailure)
        assertTrue(RfAdvisorEngine.parseCustomArrayJson("""{"elements":[$good]} extra""").isFailure)
        assertTrue(RfAdvisorEngine.parseCustomArrayJson("""{"elements":[{"x":0,"z":0,"amp":0}]}""").isFailure)
    }
}
