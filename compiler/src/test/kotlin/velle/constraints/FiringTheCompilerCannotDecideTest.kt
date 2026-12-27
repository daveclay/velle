package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Notice N1 (Reference §21; checks.md N1, under "Constraints and the rules beside them"). A rule that fires without a request is refused when the compiler finds
 * a record the rule applies to and a constraint forbids the rule's effect for. When the compiler cannot tell whether
 * such a record exists, the spec compiles and the compiler says which rule and which constraint were left undecided.
 */
class FiringTheCompilerCannotDecideTest {

    /** Closing a zone takes every shelf in the zone out of the count, through shelves the rule does not name. */
    private val closingIdleZonesNightly = """
        act Warehouse {
            name: text
        }

        act Zone {
            lastUsedOn: Date
        }

        act Shelf {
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
    fun `a nightly rule the compiler cannot decide against a count compiles, and the notice names the rule, the constraint, and what was not followed`() {
        assertEquals(emptyList(), Validator.validate(closingIdleZonesNightly).map { diagnostic -> diagnostic.toString() })
        val couldNotTell = Validator.notices(closingIdleZonesNightly).filter { notice -> notice.code == "N1" }.map { notice -> notice.message }
        assertEquals(
            listOf(
                "rule 'CloseIdle' creates a 'Closure' on the schedule Nightly, which no request sets off, and the compiler could not tell whether the 'never' " +
                    "(Warehouse where count(Shelf where zone is OpenZone) > 5) forbids that for a record the rule applies to, because it does " +
                    "not work out the value of one of `count(Shelf where zone is OpenZone)`, `exists Closure for this`. A firing the " +
                    "constraint forbids would be refused at every tick, with no request to turn away (Reference §21)",
            ),
            couldNotTell,
        )
    }
}
