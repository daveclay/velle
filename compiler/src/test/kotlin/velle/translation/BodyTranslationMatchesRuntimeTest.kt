package velle.translation

import velle.Model
import velle.Parser
import velle.RuleDecl
import velle.Value
import velle.solver.Solver
import java.math.BigInteger
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Small rule bodies built at random, each asked the guard proof's question ([RuleBodyQuestions]) and committed through
 * the real runtime on records built at random (`Replay.ofBody`, which applies the mutations `RuleFiring` computes
 * through `CommitProcessor`). The translation must never prove a body takes its record out of its condition when the
 * runtime finds a record the body leaves in it, and every example it gives must be one the runtime confirms. The seed
 * is fixed and printed, so a failure is found again by its seed.
 */
class BodyTranslationMatchesRuntimeTest {

    private val seed = 20261129L
    private val cases = 150
    private val worldsPerCase = 40

    private val guards = listOf(
        "not done", "count < 3", "label is none", "not exists Note for this",
        "not exists (Note where task == this and kind == \"a\")", "count(notes) < 2", "notes is empty",
        "not (owner is some)",
    )

    private val statements = listOf(
        "done = true", "done = false", "done = not done", "this.done = count > 1",
        "count = count + 1", "count = 5", "count = count - 1",
        "label = \"x\"", "this.label = none",
        "Note from { task: this, kind: \"a\" }", "Note from { task: this, kind: \"b\" }", "Note for this kind: \"a\"",
        "owner = (if done then none else owner)",
        "for each note in notes {\n        note.kind = \"a\"\n    }",
        "for each note in notes {\n        Note from { task: this, kind: note.kind }\n    }",
    )

    private fun spec(guard: String, body: List<String>) = """
        shape Person { name: text }
        shape Task {
            done: boolean
            count: integer
            label: text?
            owner: one Person?
        }
        shape Note {
            task: one Task
            kind: text
        }
        shape OpenTask = Task where $guard
        rule Work when OpenTask on Daily {
            ${body.joinToString("\n            ")}
        }
    """.trimIndent()

    @Test
    fun `no body is proven to leave its condition when the runtime finds a record it leaves in it`() {
        println("BodyTranslationMatchesRuntimeTest seed: $seed")
        val random = Random(seed)
        val tally = linkedMapOf("proven" to 0, "shown wrong" to 0, "not proven" to 0)
        repeat(cases) { case ->
            val guard = listOf(guards.random(random), guards.random(random)).distinct().joinToString(" and ")
            val body = List(random.nextInt(1, 4)) { statements.random(random) }
            val source = spec(guard, body)
            val model = Model(Parser.parse(source))
            if (model.diagnostics.isNotEmpty()) return@repeat
            val rule = model.rules.getValue("Work")
            val answer = Solver.forOneQuestion().use { solver -> RuleBodyQuestions(model, solver).staysInItsCondition(rule).answer }
            when (answer) {
                ConditionAnswer.Proven -> tally.merge("proven", 1, Int::plus)
                is ConditionAnswer.ShownWrong -> tally.merge("shown wrong", 1, Int::plus)
                is ConditionAnswer.NotProven -> {
                    tally.merge("not proven", 1, Int::plus)
                    if (answer.reason is NotProvenReason.FaultInVelle) fail("case $case, seed $seed: ${answer.reason}\n$source")
                }
            }
            if (answer == ConditionAnswer.Proven) checkNoWorldStays(model, rule, random, case, source)
        }
        println("BodyTranslationMatchesRuntimeTest answers: $tally")
        assertTrue(tally.getValue("proven") > 10 && tally.getValue("shown wrong") > 10, "too few of each answer to test anything: $tally")
    }

    private fun checkNoWorldStays(model: Model, rule: RuleDecl, random: Random, case: Int, source: String) {
        repeat(worldsPerCase) {
            val example = randomWorld(random)
            if (Replay.ofBody(model, example, rule) == Replayed.Confirmed) {
                fail("case $case, seed $seed: proven, but ${example.describedInWords("Task")} stays in the condition after the body\n$source")
            }
        }
    }

    /** A task, a person it may name, and up to two notes on it, each field given a value at random. */
    private fun randomWorld(random: Random): Example {
        val task = ExampleRecord("Task", BigInteger.ONE)
        val person = ExampleRecord("Person", BigInteger.TWO)
        val fields = linkedMapOf<ExampleRecord, Map<String, ExampleValue>>()
        fields[task] = mapOf(
            "done" to ExampleValue.Of(Value.VBool(random.nextBoolean())),
            "count" to ExampleValue.Of(Value.VNum(random.nextInt(-1, 5).toBigDecimal())),
            "label" to if (random.nextBoolean()) ExampleValue.Absent else ExampleValue.Of(Value.VText("y")),
            "owner" to if (random.nextBoolean()) ExampleValue.Absent else ExampleValue.ReferenceTo(person),
        )
        fields[person] = mapOf("name" to ExampleValue.Of(Value.VText("Ada")))
        repeat(random.nextInt(0, 3)) { index ->
            val note = ExampleRecord("Note", BigInteger.valueOf(10L + index))
            fields[note] = mapOf("task" to ExampleValue.ReferenceTo(task), "kind" to ExampleValue.Of(Value.VText(listOf("a", "b").random(random))))
        }
        return Example(task, fields, null, ZoneOffset.UTC)
    }

    @Test
    fun `the world builder makes the records the runtime reads`() {
        val model = Model(Parser.parse(spec("count < 100", listOf("done = true"))))
        assertEquals(emptyList(), model.diagnostics)
        val rule = model.rules.getValue("Work")
        val example = randomWorld(Random(seed))
        // `done = true` leaves `count < 100` true, so the runtime confirms the record stays in the condition
        assertEquals(Replayed.Confirmed, Replay.ofBody(model, example, rule))
    }
}
