package velle.prohibitions

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Advisory A12 (Reference §21; checks.md A12). A rule that fires without a request is refused when the compiler finds
 * a record the rule applies to and a prohibition forbids the rule's effect for. When the compiler cannot tell whether
 * such a record exists, the spec compiles and the compiler says which rule and which prohibition were left undecided.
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
    fun `a nightly rule the compiler cannot decide against a count compiles, and the advisory names the rule, the prohibition, and what was not followed`() {
        assertEquals(emptyList(), Validator.validate(closingIdleZonesNightly).map { diagnostic -> diagnostic.toString() })
        val couldNotTell = Validator.advisories(closingIdleZonesNightly).filter { advisory -> advisory.code == "A12" }.map { advisory -> advisory.message }
        assertEquals(
            listOf(
                "rule 'CloseIdle' creates a 'Closure' on the schedule Nightly, which no request sets off, and the compiler could not tell whether the 'never' " +
                    "(Warehouse where count(Shelf where zone is OpenZone) > 5) forbids that for a record the rule applies to, because it does " +
                    "not work out the value of one of `count(Shelf where zone is OpenZone)`, `exists Closure for this`. A firing the " +
                    "prohibition forbids would be refused at every tick, with no request to turn away (Reference §21)",
            ),
            couldNotTell,
        )
    }
}
