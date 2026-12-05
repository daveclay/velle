package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A `never` that reads what a rule changes (Reference §21). Over a transient act it is a refusal: it is read when
 * the request arrives, before any rule of the request runs, and V10 says nothing of it. Over a kept shape it is a
 * guarantee, and V10 says whether each rule keeps it. The tool lending is run here with the sentence written each way.
 */
class RefusalReadsAssignedFieldTest {

    private fun v10Messages(source: String): List<String> =
        Validator.validate(source).filter { diagnostic -> diagnostic.code == "V10" }.map { diagnostic -> diagnostic.message }

    private fun catalogued(name: String): String = File("src/test/resources/diagnostics/$name").readText()

    /** A tool is lent once at a time, and its return is written on the loan: rule TakeBackTool assigns `Loan.returnedOn`. */
    private val lendingWithTheReturnOnTheLoan = """
        act Tool { name: text }

        transient act Borrow { tool: one Tool }

        shape Loan {
            tool: one Tool
            returnedOn: Date?
        }

        rule LendTool when Borrow {
            Loan from { tool: tool, returnedOn: none }
        }

        transient act ReturnTool { loan: one Loan }

        rule TakeBackTool when ReturnTool {
            loan.returnedOn = today
        }

        never (Borrow where exists (tool.loans where returnedOn is none))
    """.trimIndent()

    @Test
    fun `a refusal that reads a field a rule assigns compiles, and turns away a borrowing while the tool is out`() {
        assertEquals(emptyList(), Validator.validate(lendingWithTheReturnOnTheLoan))
        val system = VelleSystem(Model(Parser.parse(lendingWithTheReturnOnTheLoan)))
        system.scope {
            val tool = assertIs<CommitResult.Accepted>(system.commit("Tool", mapOf("name" to "drill"))).id
            assertIs<CommitResult.Accepted>(system.commit("Borrow", mapOf("tool" to tool)), "nothing was out when the request arrived")
            val whileItIsOut = assertIs<CommitResult.Refused>(system.commit("Borrow", mapOf("tool" to tool)))
            assertTrue("exists (tool.loans where returnedOn is none)" in whileItIsOut.reason, whileItIsOut.reason)

            val loan = system.instancesOf("Loan").single()
            assertIs<CommitResult.Accepted>(system.commit("ReturnTool", mapOf("loan" to loan)))
            assertIs<CommitResult.Accepted>(system.commit("Borrow", mapOf("tool" to tool)), "the tool is back")
        }
    }

    @Test
    fun `a never over a kept shape that reads an assigned field is still called a guarantee`() {
        val source = catalogued("V10-guarantee-broken.velle")
        assertEquals(
            listOf(
                "the 'never' (Account where suspended) reads 'Account.suspended', which rule 'ApplySuspend' assigns, " +
                    "so it is a guarantee the rules must keep, and rule 'ApplySuspend' breaks it: firing for a Suspend " +
                    "with account the Account below, and an Account with suspended false, it leaves a record the " +
                    "prohibition forbids; change what rule 'ApplySuspend' writes so the prohibition still holds after " +
                    "it, or condition the rule so it does not fire then (Reference §21)",
            ),
            v10Messages(source),
        )
    }

    /** The tool lending with the return recorded as a record of its own. */
    private fun lendingWithReturns(prohibition: String) = """
        act Tool { name: text }
        transient act Borrow { tool: one Tool }
        shape Loan { tool: one Tool }
        shape Return { loan: one Loan  returnedOn: Date }
        rule LendTool when Borrow { Loan from { tool: tool } }
        transient act ReturnTool { loan: one Loan }
        rule TakeBackTool when ReturnTool { Return from { loan: loan, returnedOn: today } }
        $prohibition
    """.trimIndent()

    /** What each of three borrowings of one tool, with nothing returned between them, is answered. */
    private fun borrowThreeTimes(source: String): List<CommitResult> {
        assertEquals(emptyList(), Validator.validate(source))
        val system = VelleSystem(Model(Parser.parse(source)))
        return system.scope {
            val toolId = (system.commit("Tool", mapOf("name" to "drill")) as CommitResult.Accepted).id
            (1..3).map { system.commit("Borrow", mapOf("tool" to toolId)) }
        }
    }

    private fun accepted(results: List<CommitResult>): List<Boolean> = results.map { result -> result is CommitResult.Accepted }

    @Test
    fun `a refusal over the loans not yet returned is read before the request's own loan is made, so the first borrowing goes through and the second is turned away`() {
        val borrowings = borrowThreeTimes(lendingWithReturns("never (Borrow where exists (tool.loans where not exists (returns)))"))
        assertEquals(listOf(true, false, false), accepted(borrowings))
    }

    @Test
    fun `a constraint over the tool counts the request's own loan, so it too lends a tool once`() {
        val borrowings = borrowThreeTimes(lendingWithReturns("never (Tool where count(loans where not exists (returns)) > 1)"))
        assertEquals(listOf(true, false, false), accepted(borrowings))
        val secondBorrowing = assertIs<CommitResult.Refused>(borrowings[1])
        assertTrue("Tool where count(loans where not (exists (returns))) > 1" in secondBorrowing.reason, secondBorrowing.reason)
    }

    @Test
    fun `a refusal that counts on the request's own loan being there lets a second borrowing through, since it is read before the loan is made`() {
        // written for a refusal read after the request's rules, `> 1` meant "more than this request's own loan"
        val borrowings = borrowThreeTimes(lendingWithReturns("never (Borrow where count(tool.loans where not exists (returns)) > 1)"))
        assertEquals(listOf(true, true, false), accepted(borrowings))
    }
}
