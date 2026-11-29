package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What `velle compare` and the diagrams say of two examples whose condition reaches a new record
 * through a reference an existing record holds, but not in the form the compiler drops it for: a
 * read inside a filter over another shape, and a read through a reference typed with a union.
 * After the two examples come the cases the question turns on: the two forms beside an act that arrives
 * with its parts, where the commit is a true cause and the part that arrives is counted as a new record
 * of it; a reference typed with a shape others take with `is`; and the prohibitions the sequence
 * diagram lists. Each test holds today's answer (QUESTIONS.md, OQ226).
 */
class HeldReferenceResidueTest {

    private fun example(name: String) = File("../examples/$name/$name.velle").readText()

    @Test
    fun `peptides - a new greenhouse trial is still said to move a peptide through GreenhouseValidated`() {
        val report = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("peptides.velle", example("peptides")))
        val consequences = report.substringAfter("## What that changes")
        // an existing GreenhouseResult names its trial already, but the read is inside a filter over GreenhouseResult
        assertTrue(consequences.lines().any { line -> line.startsWith("- ApproveGreenhouseTrial creating a GreenhouseTrial") && "GreenhouseValidated" in line }, consequences)
    }

    @Test
    fun `gallery - commitPost is still said to check the prohibition on commenting on one's own post`() {
        val document = DiagramGen.generate(example("gallery"), "Gallery")
        val commitPost = document.substringAfter("### commitPost").substringBefore("### commit")
        // a new post is the target of no comment that exists, but the reference is typed with the union Content
        assertTrue("target.author == author" in commitPost, commitPost)
    }

    // ── the two forms beside an act that arrives with its parts ──────────────

    private val loansAtABranchArrivingWithTheirMember = """
        act Branch { name: text }

        act Member { name: text } with loans

        shape Loan {
            member: one Member
            branch: one Branch
        }

        shape BranchWithLateMember = Branch where exists (loans where member.name == "late")

        shape BranchNotice { branch: one Branch }

        rule NotifyBranch when BranchWithLateMember {
            BranchNotice from { branch: this }
        }
    """.trimIndent()

    private val commentsArrivingWithTheirPost = """
        act Post { title: text } with comments

        act Photo { caption: text }

        shape Content = Post or Photo

        shape Comment {
            target: one Content
            body: text
        }

        shape CommentOnLatePost = Comment where target is Post and target.title == "late"

        shape Flag { comment: one Comment }

        rule FlagComment when CommentOnLatePost {
            Flag from { comment: this }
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

    private fun consequencesOf(spec: String): String {
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        return SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("library.velle", spec)).substringAfter("## What that changes")
    }

    private fun ruleGraphOf(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## Rule graph").substringBefore("## Sequence diagrams")

    private fun sequenceDiagramOf(spec: String, act: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("### commit$act").substringBefore("### commit")

    @Test
    fun `a late member arriving with a loan at a branch runs the rule over branches with a late member`() {
        val sys = systemOf(loansAtABranchArrivingWithTheirMember)
        sys.scope {
            val branch = accepted(sys.commit("Branch", mapOf("name" to "Central")))
            assertEquals(0, sys.instancesOf("BranchNotice").size)

            accepted(sys.commit("Member", mapOf("name" to "late"), mapOf("loans" to listOf(mapOf("branch" to branch)))))

            assertEquals(1, sys.instancesOf("BranchNotice").size)
        }
    }

    @Test
    fun `the reports give the loan arriving with the member as a cause for that branch, beside the new member read inside the filter`() {
        val consequences = consequencesOf(loansAtABranchArrivingWithTheirMember)
        val commitMember = sequenceDiagramOf(loansAtABranchArrivingWithTheirMember, "Member")

        // the loan that arrives with the member joins the branch's loans: the cause that is true
        assertTrue("- A new Member arriving with a Loan can now make a Branch become a BranchWithLateMember." in consequences, consequences)
        assertTrue("S->>S: insert each Loan that arrives with the Member" in commitMember, commitMember)
        assertTrue("Note over S: NotifyBranch — when BranchWithLateMember" in commitMember, commitMember)
        // the read of Member's name inside the filter over the branch's loans is what keeps this line
        assertTrue("- A new Member can now make a Branch become a BranchWithLateMember." in consequences, consequences)
        assertTrue("- A new Member can now cause NotifyBranch to run." in consequences, consequences)
        assertTrue("commitMember -->|\"when BranchWithLateMember\"| NotifyBranch" in ruleGraphOf(loansAtABranchArrivingWithTheirMember), ruleGraphOf(loansAtABranchArrivingWithTheirMember))
    }

    @Test
    fun `a late post arriving with a comment runs the rule over comments on late posts`() {
        val sys = systemOf(commentsArrivingWithTheirPost)
        sys.scope {
            accepted(sys.commit("Post", mapOf("title" to "late"), mapOf("comments" to listOf(mapOf("body" to "first")))))

            assertEquals(1, sys.instancesOf("Flag").size)
        }
    }

    @Test
    fun `the reports count the comment arriving with the post, beside the new post read through the reference typed with a union`() {
        val consequences = consequencesOf(commentsArrivingWithTheirPost)
        val commitPost = sequenceDiagramOf(commentsArrivingWithTheirPost, "Post")

        // the comment that arrives with the post is a new record of the rule's own subject
        assertTrue("S->>S: insert each Comment that arrives with the Post" in commitPost, commitPost)
        assertTrue("Note over S: FlagComment — when CommentOnLatePost" in commitPost, commitPost)
        // the union Content as the type of `target` is what makes the new Post a cause by itself
        assertTrue("- A new Post can now cause FlagComment to run." in consequences, consequences)
        assertTrue("commitPost -->|\"when CommentOnLatePost\"| FlagComment" in ruleGraphOf(commentsArrivingWithTheirPost), ruleGraphOf(commentsArrivingWithTheirPost))
    }

    // ── a reference typed with a shape others take with `is` ─────────────────

    @Test
    fun `a new member and a new loan are still causes when a fine reaches them through a reference typed with a taken shape`() {
        val consequences = consequencesOf("""
            act Member { name: text }

            shape Borrowing { member: one Member }

            act Loan is Borrowing { title: text }

            act Rental is Borrowing { item: text }

            act Fine { borrowing: one Borrowing }

            shape FineOfLateMember = Fine where borrowing.member.name == "late"
        """.trimIndent())

        // no fine that exists names the new loan, and no loan or rental that exists names the new member
        for (newRecord in listOf("Loan", "Rental", "Member")) {
            assertTrue("- A new $newRecord can now make a Fine become a FineOfLateMember." in consequences, consequences)
            assertTrue("- A new $newRecord can now make a Fine stop being a FineOfLateMember." in consequences, consequences)
        }
    }

    // ── the prohibitions the sequence diagram lists ──────────────────────────

    @Test
    fun `the sequence diagram still shows a new member checking a prohibition over the loans of banned members`() {
        val spec = """
            act Member { name: text }

            act Loan {
                member: one Member
                title: text
            }

            shape LoanOfLateMember = Loan where member.name == "late"

            shape Notice { loan: one Loan }

            rule Notify when LoanOfLateMember {
                Notice from { loan: this }
            }

            never (Loan where member.name == "banned")
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        val commitMember = DiagramGen.generate(spec, "Library").substringAfter("### commitMember").substringBefore("### commit")

        // plain shapes and `one` references from the subject: the rule is gone from the frame (OQ222), the prohibition is not
        assertTrue("no rules fire inside this envelope" in commitMember, commitMember)
        assertTrue("transaction-end check — never Loan where member.name == \"banned\"" in commitMember, commitMember)
    }

    @Test
    fun `a banned member arriving with a loan is refused, and the sequence diagram shows the check`() {
        val spec = """
            act Member { name: text } with loans

            shape Loan {
                member: one Member
                title: text
            }

            never (Loan where member.name == "banned")
        """.trimIndent()
        val sys = systemOf(spec)
        sys.scope {
            val result = sys.commit("Member", mapOf("name" to "banned"), mapOf("loans" to listOf(mapOf("title" to "Dune"))))

            assertIs<CommitResult.Refused>(result, "the commit is refused: $result")
        }
        val commitMember = DiagramGen.generate(spec, "Library").substringAfter("### commitMember")
        // the frame counts the loan that arrives with the member, and the prohibition is over loans
        assertTrue("S->>S: insert each Loan that arrives with the Member" in commitMember, commitMember)
        assertTrue("transaction-end check — never Loan where member.name == \"banned\"" in commitMember, commitMember)
    }
}
