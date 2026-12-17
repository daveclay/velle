package conditionsolver.conditions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser
import velle.VType

class CallTypeTest {
    private val base = """
        Tier is one of "gold", "silver"
        shape Account {
            code: text
            tierText: text
            balance: decimal
            limit: decimal
            openedOn: Date
            closedOn: Date
        }
    """.trimIndent()

    /** The first call that the condition `shape Probe = Account where <predicate>` reads. */
    private fun call(predicate: String): Call {
        val spec = "$base\nshape Probe = Account where $predicate"
        val condition = Conditions(Model(Parser.parse(spec))).refinement("Probe")!!.condition
        val compare = assertIs<Compare>(condition)
        return listOf(compare.left, compare.right).filterIsInstance<Call>().first()
    }

    private fun check(predicate: String, type: VType?, mayBeAbsent: Boolean) {
        val call = call(predicate)
        assertEquals(type, call.type, predicate)
        assertEquals(mayBeAbsent, call.mayBeAbsentWithArguments, predicate)
    }

    @Test
    fun `length is an integer`() = check("length(code) > 3", VType.Num("integer"), false)

    @Test
    fun `lowercase is a text`() = check("lowercase(code) == \"a\"", VType.Text, false)

    @Test
    fun `abs of a decimal is a decimal`() = check("abs(balance) < 0", VType.Num("decimal"), false)

    @Test
    fun `abs of a span is a duration`() = check("abs(closedOn - openedOn) < 7 days", VType.DurationT, false)

    @Test
    fun `max of two fields is a decimal`() = check("max(balance, limit) < balance", VType.Num("decimal"), false)

    @Test
    fun `weeks of a span is an integer`() = check("weeks(closedOn - openedOn) > 2", VType.Num("integer"), false)

    @Test
    fun `number reader may be absent`() = check("number(code) > 1", VType.Num("decimal"), true)

    @Test
    fun `word reader is read as a conditional value over the text`() {
        val condition = Conditions(Model(Parser.parse("$base\nshape Probe = Account where tier(tierText) == \"gold\""))).refinement("Probe")!!.condition
        val compare = assertIs<Compare>(condition)
        val reading = assertIs<Conditional>(compare.left)
        assertEquals(Literal("none", "none"), reading.otherwise)
    }

    @Test
    fun `unknown function has no type`() = check("mystery(code) > 1", null, false)
}
