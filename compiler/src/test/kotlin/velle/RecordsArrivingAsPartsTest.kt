package velle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * An act that arrives with its parts creates the parts in the same commit (Reference §6, "Inline part
 * creation"). The running system sees them. `velle compare` and the diagrams count the commit as a new
 * record of the act alone, so what a new part can cause is said only where the condition happens to read
 * a field of the act. Each test of a report holds today's answer (QUESTIONS.md, OQ248).
 */
class RecordsArrivingAsPartsTest {

    private val loansArrivingWithTheirMember = """
        act Member { name: text } with loans

        shape Loan {
            member: one Member
            title: text
        }

        shape LoanOfLateMember = Loan where member.name == "late"

        shape Notice { loan: one Loan }

        rule Notify when LoanOfLateMember {
            Notice from { loan: this }
        }
    """.trimIndent()

    private val loansAtABranchArrivingWithTheirMember = """
        act Branch { name: text }

        act Member { name: text } with loans

        shape Loan {
            member: one Member
            branch: one Branch
            title: text
        }

        shape BranchWithLateLoan = Branch where exists (loans where title == "late")

        shape BranchNotice { branch: one Branch }

        rule NotifyBranch when BranchWithLateLoan {
            BranchNotice from { branch: this }
        }
    """.trimIndent()

    private fun systemOf(spec: String): VelleSystem {
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun accepted(result: CommitResult): Long {
        assertIs<CommitResult.Accepted>(result, "commit refused: $result")
        return result.id
    }

    private fun consequencesOf(spec: String): String =
        SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("library.velle", spec)).substringAfter("## What that changes")

    private fun ruleGraphOf(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## Rule graph").substringBefore("## Sequence diagrams")

    private fun sequenceDiagramOf(spec: String, act: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("### commit$act")

    @Test
    fun `a member arriving with a loan runs the rule over the loans of late members`() {
        val sys = systemOf(loansArrivingWithTheirMember)
        sys.scope {
            accepted(sys.commit("Member", mapOf("name" to "late"), mapOf("loans" to listOf(mapOf("title" to "Dune")))))

            assertEquals(1, sys.instancesOf("Notice").size)
        }
    }

    @Test
    fun `the reports do not say a new member can cause the rule over the loans of late members to run`() {
        // the loan is new in the member's commit, and the commit is counted as a new Member alone,
        // which the condition reaches only through the reference a loan holds (OQ222)
        assertTrue("commitMember -->" !in ruleGraphOf(loansArrivingWithTheirMember), ruleGraphOf(loansArrivingWithTheirMember))
        assertTrue("no rules fire inside this envelope" in sequenceDiagramOf(loansArrivingWithTheirMember, "Member"))
        assertTrue("cause Notify to run" !in consequencesOf(loansArrivingWithTheirMember), consequencesOf(loansArrivingWithTheirMember))
    }

    @Test
    fun `the reports say it when the condition also reads members a second way`() {
        val readTwice = loansArrivingWithTheirMember.replace(
            "Loan where member.name == \"late\"",
            "Loan where member.name == \"late\" or exists (Member where name == \"nobody\")",
        )

        assertTrue("commitMember -->|\"when LoanOfLateMember\"| Notify" in ruleGraphOf(readTwice), ruleGraphOf(readTwice))
        assertTrue("- A new Member can now cause Notify to run." in consequencesOf(readTwice), consequencesOf(readTwice))
    }

    @Test
    fun `a member arriving with a late loan at a branch runs the rule over branches with a late loan`() {
        val sys = systemOf(loansAtABranchArrivingWithTheirMember)
        sys.scope {
            val branch = accepted(sys.commit("Branch", mapOf("name" to "Central")))
            assertEquals(0, sys.instancesOf("BranchNotice").size)

            accepted(sys.commit("Member", mapOf("name" to "Ada"), mapOf("loans" to listOf(mapOf("branch" to branch, "title" to "late")))))

            assertEquals(1, sys.instancesOf("BranchNotice").size)
        }
    }

    @Test
    fun `the reports say nothing can make a branch one with a late loan or cause its rule to run`() {
        // the condition reads no field of Member, so the new Member is no cause, and the new Loan is not counted
        val consequences = consequencesOf(loansAtABranchArrivingWithTheirMember)

        assertTrue("BranchWithLateLoan." !in consequences, consequences)
        assertTrue("cause NotifyBranch to run" !in consequences, consequences)
        assertTrue("commitMember -->" !in ruleGraphOf(loansAtABranchArrivingWithTheirMember), ruleGraphOf(loansAtABranchArrivingWithTheirMember))
    }
}
