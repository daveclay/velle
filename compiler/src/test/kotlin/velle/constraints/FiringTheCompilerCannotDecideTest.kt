package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Notice N1 (Reference §21; checks.md N1, under "Constraints and the rules beside them"). A rule that fires without a
 * act is refused when the prover finds steps from an empty system that lead to a firing a constraint forbids. When
 * the prover finds records for which the constraint forbids the firing, but no sequence of steps it tried leads to
 * them, the spec compiles, and the notice shows the records and names the switch that searches longer.
 */
class FiringTheCompilerCannotDecideTest {

    /** Closing a zone takes every shelf in the zone out of the count, through shelves the rule does not name. */
    private val closingIdleZonesNightly = """
        shape Warehouse as act {
            name: text
        }

        shape Zone as act {
            lastUsedOn: Date
        }

        shape Shelf as act {
            zone: one Zone
            label: text
        }

        shape Closure {
            zone: one Zone
        }

        shape OpenZone = Zone where not exists Closure for this

        never (Warehouse where count(Shelf where zone is OpenZone) > 5)

        rule CloseIdle when (OpenZone where lastUsedOn < today - 90 days) on Nightly {
            Closure from { zone: this }
        }
    """.trimIndent()

    @Test
    fun `a nightly rule against a count that the rule can only lower compiles with no notice`() {
        // closing a zone takes the zone's shelves out of the count, so the prover finds that no firing raises the count
        assertEquals(emptyList(), Validator.validate(closingIdleZonesNightly).map { diagnostic -> diagnostic.toString() })
        assertEquals(emptyList(), Validator.notices(closingIdleZonesNightly).map { notice -> notice.toString() })
    }

    /** Each nightly firing adds a shelf to every idle zone, so nine shelves take more ticks and acts than the short search tries. */
    private val addingShelvesNightly = """
        shape Warehouse as act {
            name: text
        }

        shape Zone as act {
            idle: boolean
        }

        shape Shelf as act {
            zone: one Zone
            label: text
        }

        never (Warehouse where count(Shelf where zone.idle) > 8)

        rule AddShelf when (Zone where idle) on Nightly {
            Shelf from { zone: this, label: "spare" }
        }
    """.trimIndent()

    @Test
    fun `a nightly rule whose forbidden firing no short sequence reaches compiles, and the notice shows the records and the switch`() {
        assertEquals(emptyList(), Validator.validate(addingShelvesNightly).map { diagnostic -> diagnostic.toString() })
        val notice = Validator.notices(addingShelvesNightly).single { notice -> notice.code == "N1" }.message
        val opening = "rule 'AddShelf' creates a 'Shelf' on the schedule Nightly, which no act sets off, and the 'never' " +
            "(Warehouse where count(Shelf where zone.idle) > 8) may forbid that. The compiler found records for which"
        kotlin.test.assertTrue(notice.startsWith(opening), notice)
        kotlin.test.assertTrue("no sequence of acts and ticks of up to 6 steps from an empty system that it tried leads to them" in notice, notice)
        kotlin.test.assertTrue("The records were a first Zone with idle true" in notice, notice)
        kotlin.test.assertTrue("`velle validate --search-longer` tries longer sequences." in notice, notice)
    }
}
