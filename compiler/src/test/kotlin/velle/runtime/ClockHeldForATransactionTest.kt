package velle.runtime

import velle.*
import velle.ext.Parameter
import velle.ext.Accepts
import velle.ext.Returns
import velle.ext.Signature
import velle.ext.VelleFunction
import velle.ext.builtin.DateTimeType
import java.time.Instant
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Every read of `now` in one transaction gets the same moment, even when another
 * caller moves the system's clock while the transaction runs (Reference §5).
 *
 * The test moves the clock from inside the transaction with a function made only for
 * this test, `moveClock`. The function hands back its argument unchanged and, as it
 * does so, moves the clock from a second thread, as a second act to a server
 * would. A real function never does this: a function is pure
 * (`velle.ext.VelleFunction`). The rules that run after the move still read the moment
 * the transaction began with.
 */
class ClockHeldForATransactionTest {

    private val clockStart: Instant = Instant.parse("2026-01-01T09:00:00Z")
    private val anHour: Long = 3_600

    /** `moveClock(moment)`: returns [moment], and runs [whenCalled] on another thread first. */
    private class MoveClock(private val whenCalled: () -> Unit) : VelleFunction {
        override val name = "moveClock"
        override val namespace = "velle.probe"
        override val signatures = listOf(Signature(
            parameters = listOf(Parameter("moment", Accepts.Is(DateTimeType::class))),
            result = Returns.Is(DateTimeType::class),
            apply = { _, arguments ->
                thread { whenCalled() }.join()
                arguments[0].value
            },
        ))
    }

    private val visits = """
        shape Visit as act {
            name: text
            arrivedAt: DateTime initially now        -- filled from the clock when the act is committed
            clockMovedAt: DateTime?                  -- written by MoveTheClock, which moves the clock as it writes
            checkedAt: DateTime?                     -- written by CheckTheVisit, after the clock has moved
            lastChangedAt: timestamp on update       -- the commit's own moment, set as the rules write
        }
        rule MoveTheClock when Visit {
            clockMovedAt = moveClock(now)
        }
        rule CheckTheVisit when (Visit where clockMovedAt is some) {
            checkedAt = now
        }
    """.trimIndent()

    private fun systemOf(source: String, functions: List<VelleFunction>): VelleSystem {
        val model = Model(Parser.parse(source), TypeRegistry(emptyList(), functions))
        Validator(model).run()
        assertEquals(emptyList(), model.diagnostics.filterNot { diagnostic -> diagnostic.advisory })
        return VelleSystem(model)
    }

    /** One commit of a Visit and the four moments it recorded, read in the same scope as the commit. */
    private fun visitMoments(system: VelleSystem, name: String): List<Any?> = system.scope {
        val result = system.commit("Visit", mapOf("name" to name))
        val visit = assertIs<CommitResult.Accepted>(result, "commit refused: $result").id
        listOf("arrivedAt", "clockMovedAt", "checkedAt", "lastChangedAt").map { field -> system.get(visit, field) }
    }

    @Test
    fun `every rule in one transaction reads the moment the transaction began, though the clock moves during it`() {
        lateinit var system: VelleSystem
        system = systemOf(visits, listOf(MoveClock { system.advance(anHour) }))

        val moments = visitMoments(system, "Ada")

        assertEquals(clockStart.plusSeconds(anHour), system.now, "the clock moved while the transaction ran")
        assertEquals(List(4) { clockStart }, moments)
    }

    @Test
    fun `the next transaction reads the moved clock`() {
        lateinit var system: VelleSystem
        system = systemOf(visits, listOf(MoveClock { system.advance(anHour) }))

        visitMoments(system, "Ada")
        val secondMoments = visitMoments(system, "Bea")

        assertEquals(List(4) { clockStart.plusSeconds(anHour) }, secondMoments)
    }

    private val nightlyClosing = """
        shape Visit as act {
            name: text
            closedAt: DateTime?                      -- written by CloseTheVisit, which moves the clock as it writes
        }
        rule CloseTheVisit when (Visit where closedAt is none) on Nightly {
            closedAt = moveClock(now)
        }
    """.trimIndent()

    @Test
    fun `a tick reports and keeps the moment its rules read, though the clock moves during it`() {
        lateinit var system: VelleSystem
        system = systemOf(nightlyClosing, listOf(MoveClock { system.advance(anHour) }))
        system.scope { assertIs<CommitResult.Accepted>(system.commit("Visit", mapOf("name" to "Ada"))) }

        val report = system.tick("Nightly")

        assertEquals(clockStart.plusSeconds(anHour), system.now, "the clock moved while the tick ran")
        assertEquals(mapOf("CloseTheVisit" to 1), report.firings)
        val closedAt = system.scope { system.get(system.instancesOf("Visit").single(), "closedAt") }
        assertEquals(clockStart, closedAt)
        assertEquals(clockStart, report.at)
        assertEquals(clockStart, system.latestTick("Nightly"))
    }
}
