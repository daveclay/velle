package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.negate
import velle.conditionsolver.loadModel
import velle.conditionsolver.readingReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ReadingComparisonTest {
    private val tickets = """
        act Staff {
          name: text
          onLeave: boolean
        }
        act Ticket {
          title: text
          assignee: one Staff?
        }
        shape ActiveStaff = Staff where not onLeave
        shape UnassignedTicket = Ticket where assignee is none
        shape StaffedTicket    = Ticket where assignee is ActiveStaff
        shape UnstaffedTicket  = Ticket where assignee is not ActiveStaff
        shape UnassignedAndStaffed   = UnassignedTicket and StaffedTicket
        shape UnassignedAndUnstaffed = UnassignedTicket and UnstaffedTicket
    """.trimIndent()

    private fun conditionsOf(spec: String) = Conditions(Model(Parser.parse(spec)))

    private fun verdict(conditions: Conditions, shape: String, name: String, reading: AbsentMembership): Verdict =
        Tableau(conditions, absentMembership = reading)
            .canHold(shape, conditions.expanded(conditions.refinement(name)!!.condition))

    @Test
    fun `an unassigned and unstaffed ticket depends on the reading`() {
        val ticketConditions = conditionsOf(tickets)
        assertNotEquals(Verdict.Contradictory::class, verdict(ticketConditions, "Ticket", "UnassignedAndUnstaffed", AbsentMembership.NOT_IN_ANY)::class)
        val two = assertIs<Verdict.Contradictory>(verdict(ticketConditions, "Ticket", "UnassignedAndUnstaffed", AbsentMembership.FAILS_EITHER_WAY))
        val text = two.explanation.joinToString(" ")
        println("Explanation under reading 2: $text")
        assertTrue("reading 2" in text, text)
    }

    @Test
    fun `an unassigned and staffed ticket is contradictory under both readings`() {
        val ticketConditions = conditionsOf(tickets)
        for (reading in AbsentMembership.entries) {
            assertIs<Verdict.Contradictory>(verdict(ticketConditions, "Ticket", "UnassignedAndStaffed", reading))
        }
    }

    @Test
    fun `the comparison lists UnstaffedTicket as a pair whose verdict differs`() {
        val result = ReadingComparison.compare(conditionsOf(tickets), "tickets")
        val pair = result.findings.single { it.name == "UnstaffedTicket" && it.optionalPath == "this.assignee" }
        assertTrue(pair.differs)
        assertEquals("Ticket", pair.base)
        assertEquals("Ticket where assignee is not ActiveStaff", pair.written)
        assertTrue(result.findings.single { it.name == "StaffedTicket" }.let { !it.differs })
    }

    @Test
    fun `a member with no mentor differs between the readings`() {
        val spec = """
            act Member {
              name: text
              mentor: one Member?
            }
            shape Anyone = Member where count(Member where name == "x") >= 0
            shape Probe = Member where not (mentor is Anyone)
        """.trimIndent()
        val finding = ReadingComparison.compare(conditionsOf(spec), "members").findings.single { it.name == "Probe" }
        assertTrue(finding.differs)
        assertTrue(finding.reading1 !is Verdict.Contradictory)
        assertIs<Verdict.Contradictory>(finding.reading2)
    }

    @Test
    fun `a membership test inside a collection is listed as not checked`() {
        val spec = """
            act Staff {
              name: text
            }
            shape Named = Staff where name == "x"
            act Ticket {
              title: text
              assignee: one Staff?
            }
            act Comment {
              ticket: one Ticket
            }
            shape Busy = Ticket where count(comments where ticket.assignee is Named) > 0
        """.trimIndent()
        val result = ReadingComparison.compare(conditionsOf(spec), "x")
        println(result.unchecked)
        assertEquals(1, result.unchecked.size)
        assertTrue(result.findings.isEmpty())
    }

    @Test
    fun `a negated definition of a required boolean uses the canonical form`() {
        val spec = """
            act Staff {
              name: text
              onLeave: boolean
            }
            shape ActiveStaff = Staff where not onLeave
            shape OnLeaveNotActive = Staff where onLeave and not (this is ActiveStaff)
            shape WorkingNotActive = Staff where not onLeave and not (this is ActiveStaff)
        """.trimIndent()
        val staffConditions = conditionsOf(spec)
        val negated = negate(staffConditions.refinement("ActiveStaff")!!.condition)
        val compare = assertIs<Compare>(negated)
        assertEquals(CompareOp.EQ, compare.op)
        assertEquals(Literal("boolean", "true"), compare.right)
        assertNotEquals(Verdict.Contradictory::class, verdict(staffConditions, "Staff", "OnLeaveNotActive", AbsentMembership.NOT_IN_ANY)::class)
        assertIs<Verdict.Contradictory>(verdict(staffConditions, "Staff", "WorkingNotActive", AbsentMembership.NOT_IN_ANY))
    }

    @Test
    fun `the comparison over every example runs`() {
        val results = File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted().mapNotNull { specFile ->
            try { ReadingComparison.compare(Conditions(loadModel(specFile)), specFile.name) } catch (exception: java.io.IOException) { null } catch (exception: RuntimeException) {
                if (exception.javaClass.name.startsWith("velle.conditionsolver")) throw exception else null
            }
        }.toList()
        assertTrue(results.isNotEmpty())
        println(readingReport(results).lines().take(12).joinToString("\n"))
    }
}
