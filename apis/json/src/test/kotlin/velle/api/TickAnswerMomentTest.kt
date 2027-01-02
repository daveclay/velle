package velle.api

import velle.*
import velle.ext.Accepts
import velle.ext.Parameter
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
 * The answer to a tick names the moment the tick's rules ran at, even when another
 * request moves the system's clock while the tick runs. The test moves the clock from
 * inside the tick with a function made only for this test, `moveClock`, which hands
 * back its argument and moves the clock from a second thread, as a second request
 * would. A real function never does this: a function is pure (`velle.ext.VelleFunction`).
 */
class TickAnswerMomentTest {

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
    fun `the answer to a tick names the moment its rules ran at, though the clock moves during it`() {
        lateinit var system: VelleSystem
        val model = Model(Parser.parse(nightlyClosing), TypeRegistry(emptyList(), listOf(MoveClock { system.advance(anHour) })))
        system = VelleSystem(model, startTime = clockStart)
        val api = VelleApi(system, clock = null)
        system.scope { assertIs<CommitResult.Accepted>(system.commit("Visit", mapOf("name" to "Ada"))) }

        val answer = api.tick("Nightly")

        assertEquals(clockStart.plusSeconds(anHour), system.now, "the clock moved while the tick ran")
        assertEquals(clockStart.toString(), answer["at"])
        assertEquals(mapOf("schedule" to "Nightly", "at" to clockStart.toString()), api.latestTick("Nightly"))
    }
}
