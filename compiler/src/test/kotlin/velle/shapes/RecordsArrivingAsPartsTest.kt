package velle.shapes

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * An act that arrives with its parts creates the parts in the same commit (Reference §6, "Inline part
 * creation"). The running system sees them, and so do `velle compare`, `velle describe`, and the
 * diagrams: a commit of the act is counted as a new record of the act and of every part that can
 * arrive with it, the parts of parts among them. Each runtime test shows what the running system
 * does, and the test after it holds what the reports say of the same spec.
 */
class RecordsArrivingAsPartsTest {

    private val loansArrivingWithTheirMember = """
        shape Member as act { name: text } with loans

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
        shape Branch as act { name: text }

        shape Member as act { name: text } with loans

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

    private val allocationsArrivingWithTheLinesOfAnOrder = """
        shape Order as act { name: text } with { lines with { allocations } }

        shape Line {
            order: one Order
            sku: text
        }

        shape Allocation {
            line: one Line
            bin: text
        }

        shape Notice { allocation: one Allocation }

        rule NoteAllocation when Allocation {
            Notice from { allocation: this }
        }

        never (Allocation where bin == "closed")
    """.trimIndent()

    private val loansThatMoveNothing = """
        shape Branch as act { name: text }

        shape Member as act { name: text } with loans

        shape Loan {
            member: one Member
            title: text
        }

        shape BigBranch = Branch where name == "big"

        shape BranchNotice { branch: one Branch }

        rule NotifyBranch when BigBranch {
            BranchNotice from { branch: this }
        }

        never (Branch where name == "closed")
    """.trimIndent()

    private val membersCountedByTheirLoans = """
        shape Member as act { name: text } with loans

        shape Loan {
            member: one Member
            title: text
        }

        shape MemberWithoutLoans = Member where not exists (loans)

        shape Welcome { member: one Member }

        rule WelcomeMember when MemberWithoutLoans {
            Welcome from { member: this }
        }
    """.trimIndent()

    private val linesOfARequestThatIsNotKept = """
        act Request { name: text } with lines

        transient shape Line {
            request: one Request
            sku: text
        }

        shape BigLine = Line where sku == "big"

        shape Notice { sku: text }

        rule NoteRequest when Request {
            Notice from { sku: name }
        }

        rule NoteLine when Line {
            Notice from { sku: sku }
        }

        rule NoteBigLine when BigLine {
            Notice from { sku: sku }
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

    private fun stateFlowOf(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringBefore("## Rule graph")

    private fun ruleGraphOf(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## Rule graph").substringBefore("## Sequence diagrams")

    private fun sequenceDiagramOf(spec: String, act: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("### commit$act").substringBefore("### commit")

    private fun descriptionOf(spec: String, act: String): String = ActDescription(Model(Parser.parse(spec))).of(act)

    /** Whether the rule graph draws an edge from [source] to [rule], whatever the edge's label. */
    private fun drawsEdge(ruleGraph: String, source: String, rule: String): Boolean =
        ruleGraph.lines().any { line -> Regex("""\s*$source -\.?->(\|.*\|)? $rule""").matches(line) }

    // ── a part that is the subject of the rule ───────────────────────────────

    @Test
    fun `a member arriving with a loan runs the rule over the loans of late members`() {
        val sys = systemOf(loansArrivingWithTheirMember)
        sys.scope {
            accepted(sys.commit("Member", mapOf("name" to "late"), mapOf("loans" to listOf(mapOf("title" to "Dune")))))

            assertEquals(1, sys.instancesOf("Notice").size)
        }
    }

    @Test
    fun `the reports say a new member can cause the rule over the loans of late members to run`() {
        // the condition reaches Member only through the reference a loan holds, and no loan that exists
        // names a new member; the loan that arrives with the member is the new record that carries the cause
        val ruleGraph = ruleGraphOf(loansArrivingWithTheirMember)
        val commitMember = sequenceDiagramOf(loansArrivingWithTheirMember, "Member")

        assertTrue(drawsEdge(ruleGraph, "commitMember", "Notify"), ruleGraph)
        assertTrue("S->>S: insert each Loan that arrives with the Member" in commitMember, commitMember)
        assertTrue("Note over S: Notify — when LoanOfLateMember" in commitMember, commitMember)
        assertTrue("no rules fire inside this envelope" !in commitMember, commitMember)
        assertTrue("- A new Member can now cause Notify to run." in consequencesOf(loansArrivingWithTheirMember), consequencesOf(loansArrivingWithTheirMember))
        assertTrue("Committing it can start rule Notify, which creates a Notice." in descriptionOf(loansArrivingWithTheirMember, "Member"))
    }

    // ── a part that moves a record that already exists ───────────────────────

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
    fun `the reports say a member arriving with a loan can make a branch one with a late loan and cause its rule to run`() {
        // the condition reads no field of Member; the loan that arrives with the member is the cause
        val consequences = consequencesOf(loansAtABranchArrivingWithTheirMember)
        val ruleGraph = ruleGraphOf(loansAtABranchArrivingWithTheirMember)
        val commitMember = sequenceDiagramOf(loansAtABranchArrivingWithTheirMember, "Member")

        assertTrue("- A new Member arriving with a Loan can now make a Branch become a BranchWithLateLoan." in consequences, consequences)
        assertTrue("- A new Member can now cause NotifyBranch to run." in consequences, consequences)
        assertTrue("commitMember -->|\"when BranchWithLateLoan\"| NotifyBranch" in ruleGraph, ruleGraph)
        assertTrue("Note over S: NotifyBranch — when BranchWithLateLoan" in commitMember, commitMember)
    }

    @Test
    fun `the state-flow diagram draws the commit of a member moving a branch into the branches with a late loan`() {
        val stateFlow = stateFlowOf(loansAtABranchArrivingWithTheirMember)

        assertTrue("    out --> BranchWithLateLoan : commitMember\n" in stateFlow, stateFlow)
        // a new loan can only make the `exists` hold, so no arrow leads back out
        assertTrue("BranchWithLateLoan --> out" !in stateFlow, stateFlow)
    }

    // ── a part of a part, and a constraint over it ──────────────────────────

    @Test
    fun `an order arriving with a line and its allocation runs the rule over allocations, and a closed bin refuses it`() {
        val sys = systemOf(allocationsArrivingWithTheLinesOfAnOrder)
        sys.scope {
            fun orderWithAllocationAt(bin: String) = sys.commit(
                "Order",
                mapOf("name" to "first"),
                mapOf("lines" to listOf(mapOf("sku" to "X1", "allocations" to listOf(mapOf("bin" to bin))))),
            )

            accepted(orderWithAllocationAt("A7"))
            assertEquals(1, sys.instancesOf("Notice").size)

            assertIs<CommitResult.Refused>(orderWithAllocationAt("closed"))
        }
    }

    @Test
    fun `the reports say a new order can run the rule over the allocations of its lines, and its frame lists the check over them`() {
        val consequences = consequencesOf(allocationsArrivingWithTheLinesOfAnOrder)
        val ruleGraph = ruleGraphOf(allocationsArrivingWithTheLinesOfAnOrder)
        val commitOrder = sequenceDiagramOf(allocationsArrivingWithTheLinesOfAnOrder, "Order")

        assertTrue("- A new Order can now cause NoteAllocation to run." in consequences, consequences)
        assertTrue("commitOrder --> NoteAllocation" in ruleGraph, ruleGraph)
        assertTrue("S->>S: insert each Line that arrives with the Order" in commitOrder, commitOrder)
        assertTrue("S->>S: insert each Allocation that arrives with the Order" in commitOrder, commitOrder)
        assertTrue("Note over S: NoteAllocation — when Allocation" in commitOrder, commitOrder)
        // the constraint reads no field of Order or Line: the frame lists it because of the allocation
        assertTrue("transaction-end check — never Allocation where bin == \"closed\"" in commitOrder, commitOrder)
    }

    // ── parts that move nothing ──────────────────────────────────────────────

    @Test
    fun `the reports name no cause for an act whose parts move no condition`() {
        val consequences = consequencesOf(loansThatMoveNothing)
        val ruleGraph = ruleGraphOf(loansThatMoveNothing)
        val commitMember = sequenceDiagramOf(loansThatMoveNothing, "Member")

        assertTrue("A new Member" !in consequences, consequences)
        assertTrue("commitMember --" !in ruleGraph && "commitMember -." !in ruleGraph, ruleGraph)
        assertTrue("commitMember" !in stateFlowOf(loansThatMoveNothing), stateFlowOf(loansThatMoveNothing))
        assertTrue("no rules fire inside this envelope" in commitMember, commitMember)
        assertTrue("transaction-end check" !in commitMember, commitMember)
        assertTrue("Committing it can start" !in descriptionOf(loansThatMoveNothing, "Member"))
    }

    // ── a new record that its parts name from the moment it exists ───────────

    @Test
    fun `a member arriving with a loan is not a member without loans, and one arriving alone is`() {
        val sys = systemOf(membersCountedByTheirLoans)
        sys.scope {
            accepted(sys.commit("Member", mapOf("name" to "Ada"), mapOf("loans" to listOf(mapOf("title" to "Dune")))))
            assertEquals(0, sys.instancesOf("Welcome").size)

            accepted(sys.commit("Member", mapOf("name" to "Grace")))
            assertEquals(1, sys.instancesOf("Welcome").size)
        }
    }

    @Test
    fun `the state-flow diagram does not say every new member is born without loans when loans arrive with members`() {
        val stateFlow = stateFlowOf(membersCountedByTheirLoans)

        assertTrue("born a member" !in stateFlow, stateFlow)
        assertTrue("which side a new Member starts on depends on its committed values" in stateFlow, stateFlow)
        assertTrue("**MemberWithoutLoans** — one-way: leaving is permanent." in stateFlow, stateFlow)
        assertTrue("    MemberWithoutLoans --> post : commitMember\n" in stateFlow, stateFlow)
    }

    @Test
    fun `the state-flow diagram still says a new member is born without loans when loans arrive on their own`() {
        val loansOnTheirOwn = membersCountedByTheirLoans.replace("shape Member as act { name: text } with loans", "shape Member as act { name: text }")
            .replace("shape Loan {", "shape Loan as act {")
        assertEquals(emptyList(), Validator.validate(loansOnTheirOwn), "the spec validates")

        assertTrue("a new Member is born a member" in stateFlowOf(loansOnTheirOwn), stateFlowOf(loansOnTheirOwn))
    }

    /** A loan is never deleted and never moved here, so a member with a loan stays one. The diagram
     *  draws the one arrow in and no arrow out, and says entry is permanent. A member can arrive
     *  with its loans, so the diagram says its start is not known. */
    @Test
    fun `the state-flow diagram says entry is permanent for a refinement over the parts of an act`() {
        val membersWithLoans = membersCountedByTheirLoans.replace("Member where not exists (loans)", "Member where exists (loans)")
            .replace("MemberWithoutLoans", "MemberWithLoans")
        assertEquals(emptyList(), Validator.validate(membersWithLoans), "the spec validates")
        val stateFlow = stateFlowOf(membersWithLoans)

        assertTrue("**MemberWithLoans** — one-way: entry is permanent." in stateFlow, stateFlow)
        assertTrue("which side a new Member starts on depends on its committed values" in stateFlow, stateFlow)
        assertTrue("    pre --> MemberWithLoans : commitMember\n" in stateFlow, stateFlow)
        assertTrue("MemberWithLoans -->" !in stateFlow, stateFlow)
    }

    // ── the parts of an act that is not kept ──────────────────────────────

    @Test
    fun `a request that is not kept runs the rules over each line that arrives with it`() {
        val sys = systemOf(linesOfARequestThatIsNotKept)
        sys.scope {
            accepted(sys.commit("Request", mapOf("name" to "first"), mapOf("lines" to listOf(mapOf("sku" to "big"), mapOf("sku" to "small")))))

            // one for the act, one for each line, and one more for the big line
            assertEquals(4, sys.instancesOf("Notice").size)
        }
    }

    @Test
    fun `the reports say a new request that is not kept can run the rules over its lines`() {
        val consequences = consequencesOf(linesOfARequestThatIsNotKept)
        val ruleGraph = ruleGraphOf(linesOfARequestThatIsNotKept)
        val stateFlow = stateFlowOf(linesOfARequestThatIsNotKept)

        assertTrue("- A new Request can now cause NoteLine to run." in consequences, consequences)
        assertTrue("- A new Request can now cause NoteBigLine to run." in consequences, consequences)
        assertTrue("commitRequest --> NoteLine" in ruleGraph, ruleGraph)
        assertTrue("commitRequest -->|\"when BigLine\"| NoteBigLine" in ruleGraph, ruleGraph)
        // a line has no commit of its own: the act's commit decides which lines are big
        assertTrue("[*] --> decide : commitRequest, for each Line that arrives with it" in stateFlow, stateFlow)
        assertTrue("commitLine" !in stateFlow, stateFlow)
        assertTrue("Committing it can start rule NoteBigLine, which creates a Notice." in descriptionOf(linesOfARequestThatIsNotKept, "Request"))
    }
}
