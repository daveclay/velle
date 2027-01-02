package velle.comparison

import velle.*
import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A new record moves the condition of a record that already exists only when the condition counts or
 * tests the new record's shape, by name or as a collection. A field of that shape read through a
 * reference moves nothing, because no record that already exists names the new one. For each way a
 * condition can read such a field, a runtime test shows that the new record alone moves no existing
 * record and that the record the condition counts or tests does, and the test after it holds what
 * `velle compare` and the diagrams say of the same spec. After those come two examples, the same
 * reads beside an act that arrives with its parts, where the part is the cause, and the constraints
 * the sequence diagram lists.
 */
class NewRecordReachedThroughAReferenceTest {


    private fun example(name: String) = File("../examples/$name/$name.velle").readText()

    // ── each way a condition reads a field of a shape it neither counts nor tests ──

    /** A library whose shape `Watched` is [condition], with a rule that marks each record that becomes one,
     *  or that stops being one when [markedWhen] says `when leaving Watched`. */
    private fun library(condition: String, extra: String = "", markedWhen: String = "when Watched") = listOf(
        "shape Member as act { name: text }",
        "shape Branch as act { name: text }",
        "shape Loan as act {",
        "    member: one Member",
        "    branch: one Branch",
        "    takenOn: Date",
        "    memberName: text = member.name",
        "}",
        extra,
        "shape Watched = $condition",
        "shape Mark { note: text }",
        "rule MarkWatched $markedWhen { Mark from { note: \"moved\" } }",
    ).joinToString("\n\n")

    /** The records of one running library, committed through its acts. */
    private class Library(val sys: VelleSystem) {
        val marks: Int get() = sys.instancesOf("Mark").size

        fun member(name: String): Long = commit("Member", mapOf("name" to name))
        fun branch(name: String): Long = commit("Branch", mapOf("name" to name))
        fun loan(member: Long, branch: Long, takenOn: LocalDate = LocalDate.of(2026, 1, 1)): Long =
            commit("Loan", mapOf("member" to member, "branch" to branch, "takenOn" to takenOn))

        fun commit(act: String, fields: Map<String, Any?>): Long {
            val result = sys.commit(act, fields)
            assertIs<CommitResult.Accepted>(result, "commit refused: $result")
            return result.id
        }
    }

    private fun inLibrary(spec: String, steps: Library.() -> Unit) {
        val sys = systemOf(spec)
        sys.scope { Library(sys).steps() }
    }

    /** Neither `velle compare` nor the rule graph nor the sequence diagram gives a new [newRecord] as a cause for `Watched`. */
    private fun assertNoCause(spec: String, newRecord: String, subject: String) {
        val consequences = consequencesOf(spec)
        assertTrue("- A new $newRecord can now make a $subject become a Watched." !in consequences, consequences)
        assertTrue("- A new $newRecord can now make a $subject stop being a Watched." !in consequences, consequences)
        assertTrue("- A new $newRecord can now cause MarkWatched to run." !in consequences, consequences)
        assertTrue("commit$newRecord --" !in ruleGraphOf(spec) && "commit$newRecord -." !in ruleGraphOf(spec), ruleGraphOf(spec))
        assertTrue("no rules fire inside this envelope" in sequenceDiagramOf(spec, newRecord), sequenceDiagramOf(spec, newRecord))
    }

    /** `velle compare` says a new [newRecord] can make a [subject] become a `Watched` and can cause the rule over it to run. */
    private fun assertCause(spec: String, newRecord: String, subject: String) {
        val consequences = consequencesOf(spec)
        assertTrue("- A new $newRecord can now make a $subject become a Watched." in consequences, consequences)
        assertTrue("- A new $newRecord can now cause MarkWatched to run." in consequences, consequences)
        assertTrue("Note over S: MarkWatched — when Watched" in sequenceDiagramOf(spec, newRecord), sequenceDiagramOf(spec, newRecord))
    }

    private val readThroughOneReference = library("Loan where member.name == \"late\"")

    @Test
    fun `a new member moves no loan that reads the member's name through its reference, and a loan naming the member is born one`() {
        inLibrary(readThroughOneReference) {
            loan(member("Ada"), branch("Central"))

            val lateMember = member("late")
            assertEquals(0, marks)

            loan(lateMember, branch("North"))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give no new member as a cause for a loan that reads the member's name through its reference`() {
        assertNoCause(readThroughOneReference, newRecord = "Member", subject = "Loan")
        assertTrue("commitLoan -->|\"when Watched\"| MarkWatched" in ruleGraphOf(readThroughOneReference), ruleGraphOf(readThroughOneReference))
    }

    private val readInsideAFilter = library("Branch where exists (loans where member.name == \"late\")")

    @Test
    fun `a new member moves no branch that reads the member's name inside a filter over its loans, and a loan of that member does`() {
        inLibrary(readInsideAFilter) {
            val central = branch("Central")
            loan(member("Ada"), central)

            val lateMember = member("late")
            assertEquals(0, marks)

            loan(lateMember, central)
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan and no new member as a cause for a branch that reads the member's name inside a filter`() {
        assertNoCause(readInsideAFilter, newRecord = "Member", subject = "Branch")
        assertCause(readInsideAFilter, newRecord = "Loan", subject = "Branch")
    }

    private val readThroughADerivedField = library("Loan where memberName == \"late\"")

    @Test
    fun `a new member moves no loan that reads the member's name through a derived field`() {
        inLibrary(readThroughADerivedField) {
            loan(member("Ada"), branch("Central"))

            val lateMember = member("late")
            assertEquals(0, marks)

            loan(lateMember, branch("North"))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give no new member as a cause for a loan that reads the member's name through a derived field`() {
        assertNoCause(readThroughADerivedField, newRecord = "Member", subject = "Loan")
    }

    private val readThroughANamedRefinement = library("Loan where member is LateMember", "shape LateMember = Member where name == \"late\"")

    @Test
    fun `a new member moves no loan whose condition names a refinement of its member`() {
        inLibrary(readThroughANamedRefinement) {
            loan(member("Ada"), branch("Central"))

            val lateMember = member("late")
            assertEquals(0, marks)

            loan(lateMember, branch("North"))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give no new member as a cause for a loan whose condition names a refinement of its member`() {
        assertNoCause(readThroughANamedRefinement, newRecord = "Member", subject = "Loan")
    }

    private val readThroughTheRecordsForAnother = library(
        "Loan where exists (Notice for member where member.name == \"late\")",
        "shape Notice as act { member: one Member }",
    )

    @Test
    fun `a new member moves no loan that tests the notices for its member, and a notice for that member does`() {
        inLibrary(readThroughTheRecordsForAnother) {
            val lateMember = member("late")
            loan(lateMember, branch("Central"))
            val otherLateMember = member("late")
            assertEquals(0, marks)

            commit("Notice", mapOf("member" to otherLateMember))
            assertEquals(0, marks)

            commit("Notice", mapOf("member" to lateMember))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new notice and no new member as a cause for a loan that tests the notices for its member`() {
        assertNoCause(readThroughTheRecordsForAnother, newRecord = "Member", subject = "Loan")
        assertCause(readThroughTheRecordsForAnother, newRecord = "Notice", subject = "Loan")
    }

    private val readThroughTheOneRecordForTheSubject = library(
        "Member where (Card for this).branch.name == \"late\"",
        "shape Card as act {\n    member: one Member unique\n    branch: one Branch\n}",
    )

    @Test
    fun `a new branch moves no member that reads the branch of its one card, and a card at that branch does`() {
        inLibrary(readThroughTheOneRecordForTheSubject) {
            val ada = member("Ada")
            val grace = member("Grace")
            commit("Card", mapOf("member" to ada, "branch" to branch("Central")))

            val lateBranch = branch("late")
            assertEquals(0, marks)

            commit("Card", mapOf("member" to grace, "branch" to lateBranch))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new card and no new branch as a cause for a member that reads the branch of its one card`() {
        assertNoCause(readThroughTheOneRecordForTheSubject, newRecord = "Branch", subject = "Member")
        assertCause(readThroughTheOneRecordForTheSubject, newRecord = "Card", subject = "Member")
    }

    private val readThroughAnInverseRelationship = library("Member where exists (loans where branch.name == \"late\")")

    @Test
    fun `a new branch moves no member that reads the branch of each of its loans, and a loan at that branch does`() {
        inLibrary(readThroughAnInverseRelationship) {
            val ada = member("Ada")
            loan(ada, branch("Central"))

            val lateBranch = branch("late")
            assertEquals(0, marks)

            loan(ada, lateBranch)
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan and no new branch as a cause for a member that reads the branch of each of its loans`() {
        assertNoCause(readThroughAnInverseRelationship, newRecord = "Branch", subject = "Member")
        assertCause(readThroughAnInverseRelationship, newRecord = "Loan", subject = "Member")
    }

    private val loansCounted = library("Member where count(loans) > 1")

    @Test
    fun `a second loan makes a member one with more than one loan`() {
        inLibrary(loansCounted) {
            val ada = member("Ada")
            loan(ada, branch("Central"))
            assertEquals(0, marks)

            loan(ada, branch("North"))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan as a cause for a member whose loans are counted`() {
        assertCause(loansCounted, newRecord = "Loan", subject = "Member")
        assertNoCause(loansCounted, newRecord = "Branch", subject = "Member")
    }

    private val readThroughTheLatestOfACollection = library("Member where latest(loans by takenOn).branch.name == \"late\"")

    @Test
    fun `a new branch moves no member that reads the branch of its latest loan, and a later loan at that branch does`() {
        inLibrary(readThroughTheLatestOfACollection) {
            val ada = member("Ada")
            loan(ada, branch("Central"), takenOn = LocalDate.of(2026, 1, 1))

            val lateBranch = branch("late")
            assertEquals(0, marks)

            loan(ada, lateBranch, takenOn = LocalDate.of(2026, 1, 2))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan and no new branch as a cause for a member that reads the branch of its latest loan`() {
        assertNoCause(readThroughTheLatestOfACollection, newRecord = "Branch", subject = "Member")
        assertCause(readThroughTheLatestOfACollection, newRecord = "Loan", subject = "Member")
    }

    private val readThroughTheFirstOfACollection = library("Member where first(loans by takenOn).branch.name == \"late\"")

    @Test
    fun `a new branch moves no member that reads the branch of its first loan, and an earlier loan at that branch does`() {
        inLibrary(readThroughTheFirstOfACollection) {
            val ada = member("Ada")
            loan(ada, branch("Central"), takenOn = LocalDate.of(2026, 1, 2))

            val lateBranch = branch("late")
            assertEquals(0, marks)

            loan(ada, lateBranch, takenOn = LocalDate.of(2026, 1, 1))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan and no new branch as a cause for a member that reads the branch of its first loan`() {
        assertNoCause(readThroughTheFirstOfACollection, newRecord = "Branch", subject = "Member")
        assertCause(readThroughTheFirstOfACollection, newRecord = "Loan", subject = "Member")
    }

    private val memberTestedByNameAsWell = library("Loan where member.name == \"late\" or exists (Member where name == \"late\")")

    @Test
    fun `a new member moves an existing loan whose condition also tests members by name`() {
        inLibrary(memberTestedByNameAsWell) {
            loan(member("Ada"), branch("Central"))
            assertEquals(0, marks)

            member("late")
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new member as a cause for a loan whose condition also tests members by name`() {
        assertCause(memberTestedByNameAsWell, newRecord = "Member", subject = "Loan")
    }

    // ── a condition that counts or tests records of its own subject's shape ──

    private val otherLoansOfTheSameMember = library("Loan where exists (member.loans as other where other != this)")

    @Test
    fun `a second loan of a member moves the member's first loan, which then has another loan beside it`() {
        inLibrary(otherLoansOfTheSameMember) {
            val ada = member("Ada")
            loan(ada, branch("Central"))
            assertEquals(0, marks)

            loan(ada, branch("North"))
            // the new loan is born with another beside it, and the first loan now has one too
            assertEquals(2, marks)
        }
    }

    @Test
    fun `the reports give a new loan as a cause for a loan that tests the other loans of its member`() {
        assertCause(otherLoansOfTheSameMember, newRecord = "Loan", subject = "Loan")
        assertTrue("    out --> Watched : commitLoan\n" in stateFlowOf(otherLoansOfTheSameMember), stateFlowOf(otherLoansOfTheSameMember))
    }

    private val theOnlyLoanOfItsMember = library("Loan where not exists (member.loans as other where other != this)", markedWhen = "when leaving Watched")

    @Test
    fun `a second loan of a member makes the member's first loan stop being the only one`() {
        inLibrary(theOnlyLoanOfItsMember) {
            val ada = member("Ada")
            loan(ada, branch("Central"))
            assertEquals(0, marks)

            loan(ada, branch("North"))
            assertEquals(1, marks)
        }
    }

    @Test
    fun `the reports give a new loan as a cause for a loan to stop being the only loan of its member, and for the rule over loans that stop`() {
        val consequences = consequencesOf(theOnlyLoanOfItsMember)

        assertTrue("- A new Loan can now make a Loan stop being a Watched." in consequences, consequences)
        assertTrue("- A new Loan can now cause MarkWatched to run." in consequences, consequences)
        assertTrue(drawsEdge(ruleGraphOf(theOnlyLoanOfItsMember), "commitLoan", "MarkWatched"), ruleGraphOf(theOnlyLoanOfItsMember))
        assertTrue("Note over S: MarkWatched — when leaving Watched" in sequenceDiagramOf(theOnlyLoanOfItsMember, "Loan"), sequenceDiagramOf(theOnlyLoanOfItsMember, "Loan"))
    }

    @Test
    fun `pharmacy - a new order arriving with a prescription is said to move another prescription of the patient into conflict`() {
        val report = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("pharmacy.velle", example("pharmacy")))
        val consequences = report.substringAfter("## What that changes")

        // InteractionConflict tests the patient's other prescriptions, and the new prescription is one of them
        assertTrue("- A new PrescriberOrder arriving with a Prescription can now make a Prescription become an InteractionConflict." in consequences, consequences)
        // no prescription that exists names the new order
        assertTrue("- A new PrescriberOrder can now make a Prescription become an InteractionConflict." !in consequences, consequences)
    }

    // ── a reference typed with a union, and with a shape others take with `is` ──

    private val commentsOnLatePosts = """
        shape Post as act { title: text }

        shape Photo as act { caption: text }

        shape Content = Post or Photo

        shape Comment as act { target: one Content }

        shape CommentOnLatePost = Comment where target is Post and target.title == "late"

        shape Flag { comment: one Comment }

        rule FlagComment when CommentOnLatePost {
            Flag from { comment: this }
        }
    """.trimIndent()

    @Test
    fun `a new post moves no comment that reads the post through a reference typed with a union, and a comment on that post is born one`() {
        val sys = systemOf(commentsOnLatePosts)
        sys.scope {
            val photo = accepted(sys.commit("Photo", mapOf("caption" to "late")))
            accepted(sys.commit("Comment", mapOf("target" to photo)))

            val latePost = accepted(sys.commit("Post", mapOf("title" to "late")))
            assertEquals(0, sys.instancesOf("Flag").size)

            accepted(sys.commit("Comment", mapOf("target" to latePost)))
            assertEquals(1, sys.instancesOf("Flag").size)
        }
    }

    @Test
    fun `the reports give no new post as a cause for a comment that reads the post through a reference typed with a union`() {
        val consequences = consequencesOf(commentsOnLatePosts)

        assertTrue("A new Post can now" !in consequences, consequences)
        assertTrue("commitPost --" !in ruleGraphOf(commentsOnLatePosts), ruleGraphOf(commentsOnLatePosts))
        assertTrue("no rules fire inside this envelope" in sequenceDiagramOf(commentsOnLatePosts, "Post"), sequenceDiagramOf(commentsOnLatePosts, "Post"))
        assertTrue("- A new Comment can now cause FlagComment to run." in consequences, consequences)
    }

    private val finesOfLateMembers = """
        shape Member as act { name: text }

        shape Borrowing { member: one Member }

        shape Loan is Borrowing as act { title: text }

        shape Rental is Borrowing as act { item: text }

        shape Fine as act { borrowing: one Borrowing }

        shape FineOfLateMember = Fine where borrowing.member.name == "late"

        shape Reminder { fine: one Fine }

        rule Remind when FineOfLateMember {
            Reminder from { fine: this }
        }
    """.trimIndent()

    @Test
    fun `a new member, loan or rental moves no fine that reaches them through a reference typed with a taken shape`() {
        val sys = systemOf(finesOfLateMembers)
        sys.scope {
            val ada = accepted(sys.commit("Member", mapOf("name" to "Ada")))
            val loanOfAda = accepted(sys.commit("Loan", mapOf("member" to ada, "title" to "Dune")))
            accepted(sys.commit("Fine", mapOf("borrowing" to loanOfAda)))

            val lateMember = accepted(sys.commit("Member", mapOf("name" to "late")))
            accepted(sys.commit("Loan", mapOf("member" to lateMember, "title" to "Emma")))
            val rentalOfLateMember = accepted(sys.commit("Rental", mapOf("member" to lateMember, "item" to "drill")))
            assertEquals(0, sys.instancesOf("Reminder").size)

            accepted(sys.commit("Fine", mapOf("borrowing" to rentalOfLateMember)))
            assertEquals(1, sys.instancesOf("Reminder").size)
        }
    }

    @Test
    fun `the reports give no new member, loan or rental as a cause for a fine that reaches them through a reference typed with a taken shape`() {
        val consequences = consequencesOf(finesOfLateMembers)

        // no fine that exists names the new loan or rental, and no loan or rental that exists names the new member
        for (newRecord in listOf("Loan", "Rental", "Member")) assertTrue("A new $newRecord can now" !in consequences, consequences)
        assertTrue("- A new Fine can now cause Remind to run." in consequences, consequences)
    }

    // ── a new record of the condition's own subject ──────────────────────────

    private fun loansThatOrderTheNext(rankOfTheNext: String) = """
        shape Loan as act {
            rank: integer
            nextRank: integer
            done: boolean initially false
        }

        rule OrderNext when (Loan where rank == 1 and not done) {
            done = true
            Loan from { rank: $rankOfTheNext, nextRank: 0 }
        }
    """.trimIndent()

    @Test
    fun `a rule that creates a record of its own subject runs again over that record when it holds the condition`() {
        val sys = systemOf(loansThatOrderTheNext("nextRank"))
        sys.scope {
            accepted(sys.commit("Loan", mapOf("rank" to 1, "nextRank" to 1)))

            // the first loan, the loan it ordered, and the loan that one ordered, which is of rank 0
            assertEquals(3, sys.instancesOf("Loan").size)
        }
    }

    @Test
    fun `the rule graph draws a rule that creates a record of its own subject as a cause of itself`() {
        val ruleGraph = ruleGraphOf(loansThatOrderTheNext("nextRank"))

        assertTrue("OrderNext -->|\"inserts Loan — feeds its own condition\"| OrderNext" in ruleGraph, ruleGraph)
    }

    @Test
    fun `the rule graph draws no such cause when the record the rule creates is born outside its condition`() {
        val ruleGraph = ruleGraphOf(loansThatOrderTheNext("2"))

        assertTrue("inserts Loan" !in ruleGraph, ruleGraph)
    }

    private val loansLeavingOpen = """
        shape Loan as act { title: text }

        act Close { loan: one Loan }

        rule CloseLoan when Close {
            loan.title = "closed"
        }

        shape Open = Loan where title == "open"

        shape Receipt { loan: one Loan }

        rule NoteClosed when leaving Open {
            Receipt from { loan: this }
        }
    """.trimIndent()

    @Test
    fun `a new loan leaves no refinement, and a loan that is closed leaves the open loans`() {
        val sys = systemOf(loansLeavingOpen)
        sys.scope {
            val openLoan = accepted(sys.commit("Loan", mapOf("title" to "open")))
            accepted(sys.commit("Loan", mapOf("title" to "closed")))
            assertEquals(0, sys.instancesOf("Receipt").size)

            accepted(sys.commit("Close", mapOf("loan" to openLoan)))
            assertEquals(1, sys.instancesOf("Receipt").size)
        }
    }

    @Test
    fun `the sequence diagram of a new loan does not run the rule over loans leaving a refinement, and that of closing one does`() {
        val commitLoan = sequenceDiagramOf(loansLeavingOpen, "Loan")
        val commitClose = sequenceDiagramOf(loansLeavingOpen, "Close")

        assertTrue("no rules fire inside this envelope" in commitLoan, commitLoan)
        assertTrue("Note over S: NoteClosed — when leaving Open" in commitClose, commitClose)
    }

    // ── two examples ─────────────────────────────────────────────────────────

    @Test
    fun `peptides - a new greenhouse trial is not said to move a peptide through GreenhouseValidated, and a new result is`() {
        val report = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("peptides.velle", example("peptides")))
        val consequences = report.substringAfter("## What that changes")
        // every GreenhouseResult that exists names its trial already, and none names a new one
        assertTrue(consequences.lines().none { line -> line.startsWith("- ApproveGreenhouseTrial creating a GreenhouseTrial") && "GreenhouseValidated" in line }, consequences)
        assertTrue("- RecordGreenhouseResult creating a GreenhouseResult can now make a Peptide become a GreenhouseValidated." in consequences, consequences)
    }

    @Test
    fun `gallery - the frame of a new post does not list the constraint on commenting on one's own post, and that of a new comment does`() {
        val document = DiagramGen.generate(example("gallery"), "Gallery")
        val commitPost = document.substringAfter("### commitPost").substringBefore("### commit")
        val commitComment = document.substringAfter("### commitComment").substringBefore("### commit")

        // a new post is the target of no comment that exists
        assertTrue("target.author == author" !in commitPost, commitPost)
        assertTrue("transaction-end check — never Comment where (target is Post) and (target.author == author)" in commitComment, commitComment)
    }

    @Test
    fun `examples - the comparison names no new record that the condition only reads through a reference`() {
        // each line named a new record that no record already there names: a Note no BareEdit names, an Order
        // no ChangeShippingAddress names, a Drug no StockLot of a Fill names, an AssayProtocol no LabExperiment names
        val linesThatAreGone = mapOf(
            "partition-drift/partition_drift" to "- MaterializeNote creating a Note can now make a BareEdit become an ApplicableBareEdit.",
            "payments/payments" to "- AcceptOrder can now cause ApplyAddressChange to run.",
            "pharmacy/pharmacy" to "- A new Drug can now cause LogControlled to run.",
            "peptides/peptides" to "- A new AssayProtocol can now make a LabExperiment become a HitExperiment.",
        )
        for ((spec, line) in linesThatAreGone) {
            val report = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("spec.velle", File("../examples/$spec.velle").readText()))
            assertTrue(line !in report, "$spec still says: $line")
        }
    }

    @Test
    fun `examples - a frame lists no rule over records leaving a refinement for a record the frame only creates`() {
        // a new Listing leaves no refinement, and neither does a new Member
        val moderation = DiagramGen.generate(example("moderation"), "Moderation").substringAfter("### commitListing").substringBefore("### commit")
        val membership = DiagramGen.generate(example("membership"), "Membership").substringAfter("### commitSignUp").substringBefore("### commit")

        assertTrue("AnnouncePublication — when leaving not deleted Draft" !in moderation, moderation)
        assertTrue("CloseDelinquencyEpisode — when leaving Delinquent" !in membership, membership)
    }

    // ── a filter and a union beside an act that arrives with its parts ──────────────

    private val loansAtABranchArrivingWithTheirMember = """
        shape Branch as act { name: text }

        shape Member as act { name: text } with loans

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
        shape Post as act { title: text } with comments

        shape Photo as act { caption: text }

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

    /** Whether the rule graph draws an edge from [source] to [rule], whatever the edge's label. */
    private fun drawsEdge(ruleGraph: String, source: String, rule: String): Boolean =
        ruleGraph.lines().any { line -> Regex("""\s*$source -\.?->(\|.*\|)? $rule""").matches(line) }

    private fun stateFlowOf(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringBefore("## Rule graph")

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
    fun `the reports give the loan arriving with the member as the cause for that branch, and not the new member read inside the filter`() {
        val consequences = consequencesOf(loansAtABranchArrivingWithTheirMember)
        val commitMember = sequenceDiagramOf(loansAtABranchArrivingWithTheirMember, "Member")

        // the loan that arrives with the member joins the branch's loans: the cause that is true
        assertTrue("- A new Member arriving with a Loan can now make a Branch become a BranchWithLateMember." in consequences, consequences)
        assertTrue("S->>S: insert each Loan that arrives with the Member" in commitMember, commitMember)
        assertTrue("Note over S: NotifyBranch — when BranchWithLateMember" in commitMember, commitMember)
        // the member on its own moves no branch: no loan that exists names it
        assertTrue("- A new Member can now make a Branch become a BranchWithLateMember." !in consequences, consequences)
        // the commit of a member is what holds the loan, so the rule is drawn from commitMember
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
    fun `the reports draw the rule over comments from the comment arriving with the post`() {
        val consequences = consequencesOf(commentsArrivingWithTheirPost)
        val commitPost = sequenceDiagramOf(commentsArrivingWithTheirPost, "Post")

        // the comment that arrives with the post is a new record of the rule's own subject
        assertTrue("S->>S: insert each Comment that arrives with the Post" in commitPost, commitPost)
        assertTrue("Note over S: FlagComment — when CommentOnLatePost" in commitPost, commitPost)
        // the commit of a post is what holds the comment, so the rule is drawn from commitPost
        assertTrue("- A new Post can now cause FlagComment to run." in consequences, consequences)
        assertTrue(drawsEdge(ruleGraphOf(commentsArrivingWithTheirPost), "commitPost", "FlagComment"), ruleGraphOf(commentsArrivingWithTheirPost))
    }

    // ── the constraints the sequence diagram lists ──────────────────────────

    private val loansOfBannedMembers = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            title: text
        }

        shape LoanOfLateMember = Loan where member.name == "late"

        shape Notice { loan: one Loan }

        rule Notify when LoanOfLateMember {
            Notice from { loan: this }
        }

        never (Loan where member.name == "banned")

        never (Member where count(loans) > 1)
    """.trimIndent()

    @Test
    fun `a banned member is accepted, a loan naming one is refused, and so is a second loan of one member`() {
        val sys = systemOf(loansOfBannedMembers)
        sys.scope {
            val bannedMember = accepted(sys.commit("Member", mapOf("name" to "banned")))
            assertIs<CommitResult.Refused>(sys.commit("Loan", mapOf("member" to bannedMember, "title" to "Dune")))

            val ada = accepted(sys.commit("Member", mapOf("name" to "Ada")))
            accepted(sys.commit("Loan", mapOf("member" to ada, "title" to "Dune")))
            assertIs<CommitResult.Refused>(sys.commit("Loan", mapOf("member" to ada, "title" to "Emma")))
        }
    }

    @Test
    fun `the frame of a new member lists the constraint over members and not the one over the loans of banned members`() {
        val commitMember = sequenceDiagramOf(loansOfBannedMembers, "Member")

        assertTrue("no rules fire inside this envelope" in commitMember, commitMember)
        // no loan that exists names the new member, so the commit can break no constraint over loans
        assertTrue("never Loan where member.name == \"banned\"" !in commitMember, commitMember)
        // the new member is a record of the shape the second constraint is over
        assertTrue("transaction-end check — never Member where count(loans) > 1" in commitMember, commitMember)
    }

    @Test
    fun `the frame of a new loan lists the constraint over loans and the one that counts a member's loans`() {
        val commitLoan = sequenceDiagramOf(loansOfBannedMembers, "Loan")

        assertTrue("transaction-end check — never Loan where member.name == \"banned\"" in commitLoan, commitLoan)
        assertTrue("transaction-end check — never Member where count(loans) > 1" in commitLoan, commitLoan)
    }

    private val borrowingRefusedAfterTwoLoans = """
        shape Member as act { name: text }

        shape Gift as act {
            member: one Member
            title: text
        }

        act Borrow {
            member: one Member
            title: text
        }

        shape Loan {
            member: one Member
            title: text
        }

        rule LendGift when Gift {
            Loan from { member: member, title: title }
        }

        rule Lend when Borrow {
            Loan from { member: member, title: title }
        }

        never (Borrow where count(member.loans) > 2)
    """.trimIndent()

    @Test
    fun `gifts that take a member past two loans are accepted, and a request to borrow by that member is then refused`() {
        val sys = systemOf(borrowingRefusedAfterTwoLoans)
        sys.scope {
            val member = accepted(sys.commit("Member", mapOf("name" to "Ada")))
            accepted(sys.commit("Borrow", mapOf("member" to member, "title" to "Dune")))

            accepted(sys.commit("Gift", mapOf("member" to member, "title" to "Emma")))
            accepted(sys.commit("Gift", mapOf("member" to member, "title" to "Ulysses")))

            assertIs<CommitResult.Refused>(sys.commit("Borrow", mapOf("member" to member, "title" to "Persuasion")))
        }
    }

    @Test
    fun `a constraint over a request that is not kept is listed in the frame of that request alone`() {
        val check = "transaction-end check — never Borrow where count(member.loans) > 2"

        assertTrue(check in sequenceDiagramOf(borrowingRefusedAfterTwoLoans, "Borrow"), sequenceDiagramOf(borrowingRefusedAfterTwoLoans, "Borrow"))
        // a gift creates a loan the constraint counts, and no act to borrow exists in that commit
        assertTrue(check !in sequenceDiagramOf(borrowingRefusedAfterTwoLoans, "Gift"), sequenceDiagramOf(borrowingRefusedAfterTwoLoans, "Gift"))
    }

    @Test
    fun `a banned member arriving with a loan is refused, and the sequence diagram shows the check`() {
        val spec = """
            shape Member as act { name: text } with loans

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
        // the frame counts the loan that arrives with the member, and the constraint is over loans
        assertTrue("S->>S: insert each Loan that arrives with the Member" in commitMember, commitMember)
        assertTrue("transaction-end check — never Loan where member.name == \"banned\"" in commitMember, commitMember)
    }
}
