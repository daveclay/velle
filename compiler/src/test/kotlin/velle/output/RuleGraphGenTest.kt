package velle.output

import velle.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RuleGraphGenTest {

    private val doc = DiagramGen.generate(File("../examples/billing/billing.velle").readText(), "Billing")
    private val graph = doc.substringAfter("## Rule graph").substringBefore("## Sequence diagrams")

    @Test
    fun `boundary nevers become accept-refuse diamonds`() {
        // LineItem's two boundary nevers fold into one question
        assertTrue("commitLineItem --> qLineItem{\"quantity <= 0 or price < 0 ?\"}" in graph)
        assertTrue("qLineItem -->|\"violated — refused, nothing begins\"| refLineItem([\"refusal\"])" in graph)
        assertTrue("qLineItem -->|\"passes\"| envLineItem[\"the LineItem envelope\"]" in graph)
    }

    /** OQ157: the graph draws an unstored act only through its partitions, so SubmitPayment,
     *  which has a refusal and a rule of its own and no partition, is drawn doing nothing.
     *  This pins what is drawn today; the fix turns each assertion around. */
    @Test
    fun `an unstored act with no partition is drawn with no refusal and no rule`() {
        assertFalse("qSubmitPayment" in graph, "never (SubmitPayment where amount <= 0) has no diamond")
        assertFalse("commitSubmitPayment --" in graph, "rule RecordPayment when SubmitPayment has no edge")
        assertFalse("commitSignUp --" in graph, "rule AdmitCustomer when SignUp has no edge")
        assertFalse("commitBillCustomer --" in graph, "rule OpenInvoice when BillCustomer has no edge")
    }

    @Test
    fun `guarded fan-out carries conditions without claiming exclusivity`() {
        assertTrue("RecordPayment -->|\"inserts Payment\"| TrackLargestPayment" in graph, "unconditional firing has no guard label")
        assertTrue("RecordPayment -->|\"inserts Payment — when PaidInvoice\"| SendReceipt" in graph)
    }

    @Test
    fun `transient complement partitions render as a total decision diamond`() {
        assertTrue("commitChangeDueDate --> qChangeDueDate{\"invoice is IssuedInvoice ?\"}" in graph)
        assertTrue("qChangeDueDate -->|\"yes — exactly one branch, the guards exclude each other and cover every ChangeDueDate\"| RecordDueChangeRefusal" in graph)
        assertTrue("qChangeDueDate -->|\"no\"| ApplyDueChange" in graph)
    }

    @Test
    fun `direction proofs prune impossible edges`() {
        // an ArchiveRequest moves toward membership: it cannot cause the leaving rule
        assertFalse("commitArchiveRequest -->" in graph)
        assertFalse("commitArchiveRequest -.->" in graph)
        assertTrue("commitUnarchiveRequest -->|\"when leaving ArchivedInvoice\"| NoteUnarchival" in graph)
        // a new Invoice is provably in no refinement: the rule that opens one wakes nothing
        assertFalse("OpenInvoice --" in graph)
    }

    /** OQ158: a payment only lowers a balance, so it can quiet RemindOverdue and never arm it.
     *  That was proven while `never (Payment where amount <= 0)` stood on the record. The refusal
     *  now stands on the transient SubmitPayment and the proof does not follow the amount through
     *  rule RecordPayment, so the arming edge is drawn. This pins what is drawn today. */
    @Test
    fun `a payment is drawn arming the overdue sweep`() {
        assertTrue("RecordPayment -.->|\"inserts Payment — swept every Weekly — when ActionableOverdue …\"| RemindOverdue" in graph)
    }

    @Test
    fun `boundary-crossing edges are dotted and labeled`() {
        assertTrue("SendReceipt -.->|\"inserts Receipt — after commit, healed every Hourly\"| EmailReceipt" in graph)
        assertTrue("envLineItem -.->|\"swept every Weekly — when ActionableOverdue …\"| RemindOverdue" in graph)
        assertTrue("ApplyDueChange -.->|\"writes Invoice.due — swept every Weekly — when ActionableOverdue …\"| RemindOverdue" in graph)
    }

    @Test
    fun `guard-disarm feedback renders as annotated self-loops`() {
        assertTrue("EmailReceipt -.->|\"inserts ReceiptEmail — disarms its own guard\"| EmailReceipt" in graph)
        assertTrue("RemindOverdue -.->|\"inserts Reminder — disarms its own guard\"| RemindOverdue" in graph)
    }

    @Test
    fun `long conditions truncate to a legend`() {
        assertTrue("- **RemindOverdue** fires when ActionableOverdue where not (exists (Reminder" in graph)
    }

    // ── the guard on an edge from a new record: proven to hold, proven not to hold, not known ──

    private fun ruleGraphOf(spec: String): String {
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        return DiagramGen.generate(spec, "Library").substringAfter("## Rule graph").substringBefore("## Sequence diagrams")
    }

    private val noticeOfALoan = """
        shape Notice { loan: one Loan }

        rule Notify when NotedLoan {
            Notice from { loan: this }
        }
    """.trimIndent()

    /** Whether a new Loan is a NotedLoan depends on the title its caller gives it. */
    @Test
    fun `an edge from an act keeps the rule's guard when the condition is not known for a new record`() {
        val ruleGraph = ruleGraphOf("""
            shape Loan as act { title: text }

            shape NotedLoan = Loan where title == "late"

        """.trimIndent() + "\n" + noticeOfALoan)

        assertTrue("    commitLoan -->|\"when NotedLoan\"| Notify\n" in ruleGraph, ruleGraph)
    }

    /** No fine names a Loan that is only now being created, so every new Loan has none. */
    @Test
    fun `an edge from an act has no guard when the condition is proven for every new record`() {
        val ruleGraph = ruleGraphOf("""
            shape Loan as act { title: text }

            shape Fine { loan: one Loan }

            shape NotedLoan = Loan where count(fines) == 0

        """.trimIndent() + "\n" + noticeOfALoan)

        assertTrue("    commitLoan --> Notify\n" in ruleGraph, ruleGraph)
    }

    @Test
    fun `an act has no edge to a rule whose condition is proven not to hold for a new record`() {
        val ruleGraph = ruleGraphOf("""
            shape Loan as act { title: text }

            shape Fine { loan: one Loan }

            shape NotedLoan = Loan where count(fines) > 0

        """.trimIndent() + "\n" + noticeOfALoan)

        assertFalse("commitLoan --" in ruleGraph, ruleGraph)
    }

    /** A condition written in the rule itself is not known for a new Loan either, and is printed as the rule spells it. */
    @Test
    fun `an edge from an act keeps a guard written in the rule when it is not known for a new record`() {
        val ruleGraph = ruleGraphOf("""
            shape Loan as act { title: text }

            shape Notice { loan: one Loan }

            rule Notify when (Loan where title == "late") {
                Notice from { loan: this }
            }
        """.trimIndent())

        assertTrue("    commitLoan -->|\"when Loan where title == 'late'\"| Notify\n" in ruleGraph, ruleGraph)
    }

    /** The rule gives the new Loan a title it reads from the act, so the title is not known. */
    @Test
    fun `an edge from a rule keeps the guard when the value the rule gives is not known`() {
        val ruleGraph = ruleGraphOf("""
            shape Request as act { title: text }

            shape Loan {
                request: one Request
                title: text
            }

            shape NotedLoan = Loan where title == "late"

            rule OpenLoan when Request {
                Loan from { request: this, title: title }
            }

        """.trimIndent() + "\n" + noticeOfALoan)

        assertTrue("    OpenLoan -->|\"inserts Loan — when NotedLoan\"| Notify\n" in ruleGraph, ruleGraph)
    }

    /** A Loan arrives with its Member, with the title the caller gives it. */
    @Test
    fun `an edge from an act to a rule over its part keeps the guard when the condition is not known for a new part`() {
        val ruleGraph = ruleGraphOf("""
            shape Member as act { name: text } with loans

            shape Loan {
                member: one Member
                title: text
            }

            shape NotedLoan = Loan where title == "late"

        """.trimIndent() + "\n" + noticeOfALoan)

        assertTrue("    commitMember -->|\"when NotedLoan\"| Notify\n" in ruleGraph, ruleGraph)
    }

    /** A Line of an Act that is not kept, whose surcharge is always 0. */
    private fun partsOfATransientAct(notedLine: String): String = """
        act Request { name: text } with lines

        transient shape Line {
            request: one Request
            sku: text
            surcharge: integer = 0
        }

        shape NotedLine = Line where $notedLine

        shape Notice { sku: text }

        rule NoteRequest when Request {
            Notice from { sku: name }
        }

        rule NoteLine when NotedLine {
            Notice from { sku: sku }
        }
    """.trimIndent()

    @Test
    fun `an edge from an unstored act to a rule over its part keeps the guard when the condition is not known`() {
        val ruleGraph = ruleGraphOf(partsOfATransientAct("sku == \"big\""))

        assertTrue("    commitRequest -->|\"when NotedLine\"| NoteLine\n" in ruleGraph, ruleGraph)
    }

    @Test
    fun `an edge from an unstored act to a rule over its part has no guard when the condition is proven`() {
        val ruleGraph = ruleGraphOf(partsOfATransientAct("surcharge == 0"))

        assertTrue("    commitRequest --> NoteLine\n" in ruleGraph, ruleGraph)
    }

    @Test
    fun `a rule over a part whose condition is proven not to hold is refused before any graph is drawn`() {
        val refused = Validator.validate(partsOfATransientAct("surcharge > 0")).map { diagnostic -> diagnostic.toString() }

        assertEquals(1, refused.size, refused.toString())
        assertTrue(refused.single().startsWith("[V39] no record can ever be a 'NotedLine'"), refused.single())
    }

    /** OQ260: a committer may give `priority` another value than its starting value, and an Order
     *  committed with priority 5 runs Notify. The graph and the state-flow diagram read the starting
     *  value as the value of every new Order. This pins what is drawn today; the fix draws
     *  `commitOrder -->|"when Urgent"| Notify` and no arrow that starts every new Order outside. */
    @Test
    fun `an act whose committer may replace a starting value is drawn as if every new record had it`() {
        val spec = """
            shape Order as act { name: text, priority: integer initially 0 }

            shape Urgent = Order where priority > 0

            shape Notice { order: one Order }

            rule Notify when Urgent {
                Notice from { order: this }
            }
        """.trimIndent()
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            system.commit("Order", mapOf("name" to "rush", "priority" to 5L))
            assertEquals(1, system.instancesOf("Notice").size, "the rule runs for an Order committed with priority 5")
        }

        assertFalse("commitOrder --" in ruleGraphOf(spec), ruleGraphOf(spec))
        val stateFlow = DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringBefore("## Rule graph")
        assertTrue("    [*] --> out : a new Order\n" in stateFlow, stateFlow)
    }

    /** OQ261: OpenLoan gives no `returned`, so every Loan it creates starts with `returned` false and
     *  is a NotedLoan. A true-or-false field is not read at birth, so the edge keeps its guard.
     *  This pins what is drawn today; the fix draws `OpenLoan -->|"inserts Loan"| Notify`. */
    @Test
    fun `an edge from a rule keeps the guard over a true-or-false field the rule leaves at its starting value`() {
        val ruleGraph = ruleGraphOf("""
            shape Request as act { title: text }

            shape Loan {
                request: one Request
                returned: boolean initially false
            }

            shape NotedLoan = Loan where not returned

            rule OpenLoan when Request {
                Loan from { request: this }
            }

        """.trimIndent() + "\n" + noticeOfALoan)

        assertTrue("    OpenLoan -->|\"inserts Loan — when NotedLoan\"| Notify\n" in ruleGraph, ruleGraph)
    }
}
