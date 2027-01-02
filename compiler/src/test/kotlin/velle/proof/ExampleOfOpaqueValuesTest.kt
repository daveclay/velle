package velle.proof

import velle.Model
import velle.Parser
import velle.RefName
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * An example the solver gives is made into records and read by the runtime (checks.md V9). These pin two values
 * the example once carried in a form the runtime read differently, which made the compiler report a fault in
 * Velle on a correct spec: a `uuid` equal to a constant of the spec, and a value of a type declared by its words.
 */
class ExampleOfOpaqueValuesTest {

    private fun canHold(spec: String, base: String, refinement: String): ConditionAnswer {
        val model = Model(Parser.parse(spec.trimIndent()))
        return ProverAnswers(model).canAllHold(base, listOf(Condition.Membership(RefName(refinement))))
    }

    @Test
    fun `a record whose uuid equals a constant of the spec is an example the runtime confirms`() {
        val answer = canHold("""
            shape Shop as act { code: uuid }
            shape Known = Shop where code == "123e4567-e89b-12d3-a456-426614174000"
        """, "Shop", "Known")
        assertIs<ConditionAnswer.ShownWrong>(answer, answer.toString())
    }

    @Test
    fun `a record whose uuid differs from a constant of the spec is an example the runtime confirms`() {
        val answer = canHold("""
            shape Shop as act { code: uuid }
            shape Unknown = Shop where code != "00000000-0000-0000-0000-000000000000"
        """, "Shop", "Unknown")
        assertIs<ConditionAnswer.ShownWrong>(answer, answer.toString())
    }

    @Test
    fun `a record whose word is the one its type's reading function reads from a text is an example the runtime confirms`() {
        val answer = canHold("""
            Role is one of "pharmacist", "technician", "admin"
            shape Staff as act {
                role: Role
                wanted: text
            }
            shape Matched = Staff where role(wanted) == role
        """, "Staff", "Matched")
        assertIs<ConditionAnswer.ShownWrong>(answer, answer.toString())
    }
}
