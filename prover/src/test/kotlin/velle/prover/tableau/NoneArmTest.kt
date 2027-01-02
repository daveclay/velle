package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import velle.Model
import velle.Parser

/** Tests that a presence test on a derived value whose definition has a `none` arm is decided in the branch that picks the `none` arm. */
class NoneArmTest {
    private val ask = "shape Ask as act { note: text  selfIfX: one Ask? = if note == \"x\" then this else none  selfIfNotX: one Ask? = if note == \"x\" then none else this }"

    private fun answer(predicate: String): String {
        val c = Conditions(Model(Parser.parse("$ask\nshape Probe = Ask where $predicate")))
        val v = Tableau(c).canHold("Ask", c.expanded(c.refinement("Probe")!!.condition))
        return v.javaClass.simpleName
    }

    @Test
    fun `a value that is none in the else arm can be none when the test of the arm fails`() {
        assertEquals("Possible", answer("note == \"y\" and selfIfX is none"))
    }

    @Test
    fun `a value that is none in the else arm is never some when the test of the arm fails`() {
        assertEquals("Contradictory", answer("note == \"y\" and selfIfX is some"))
    }

    @Test
    fun `a value that is none in the else arm is never none when the test of the arm holds`() {
        assertEquals("Contradictory", answer("note == \"x\" and selfIfX is none"))
    }

    @Test
    fun `a value that is none in the then arm can be none when the test of the arm holds`() {
        assertEquals("Possible", answer("note == \"x\" and selfIfNotX is none"))
    }

    @Test
    fun `a value that is none in the then arm is never some when the test of the arm holds`() {
        assertEquals("Contradictory", answer("note == \"x\" and selfIfNotX is some"))
    }
}
