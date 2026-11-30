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
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Small rule bodies built at random, each asked the second question of V2 ([RuleBodyQuestions.changesWhenFiredAgain]):
 * does firing the body again, at the same moment, from the state the first firing left, change anything but a field
 * declared `tolerates duplication`? For each body the solver proves changes nothing, the real runtime fires it twice
 * in a row on records built at random (`Replay.ofRepeat`, which applies the mutations `RuleFiring` computes through
 * `CommitProcessor`), and the stored state after the second firing must equal the state after the first, apart from
 * the tolerated field. Every example the solver gives must be one the runtime confirms. The seed is fixed and printed,
 * so a failure is found again by its seed.
 */
class RepeatTranslationMatchesRuntimeTest {

    private val seed = 20261201L
    private val cases = 150
    private val worldsPerCase = 40

    private val conditions = listOf(
        "count > -100", "not done", "done", "count < 3", "label is none", "not exists Note for this",
        "count(notes) < 2", "notes is empty", "owner is some",
    )

    private val statements = listOf(
        "done = true", "done = false", "done = not done", "this.done = count > 1",
        "count = count + 1", "count = 5", "count = count(notes)", "count = (if done then 1 else 2)",
        "label = \"x\"", "this.label = none", "label = (if owner is some then \"o\" else \"n\")",
        "tally = tally + 1", "tally = count",
        "Note from { task: this, kind: \"a\" }",
        "owner = (if done then none else owner)",
        "for each note in notes {\n        note.kind = \"a\"\n    }",
    )

    private fun spec(condition: String, body: List<String>) = """
        shape Person { name: text }
        shape Task {
            done: boolean
            count: integer
            label: text?
            owner: one Person?
            tally: integer initially 0 tolerates duplication
        }
        shape Note {
            task: one Task
            kind: text
        }
        shape Watched = Task where $condition
        rule Work when Watched on Daily {
            ${body.joinToString("\n            ")}
        }
    """.trimIndent()

    @Test
    fun `no body is proven to repeat harmlessly when the runtime finds a second firing that changes something`() {
        println("RepeatTranslationMatchesRuntimeTest seed: $seed")
        val random = Random(seed)
        val tally = linkedMapOf("proven" to 0, "shown wrong" to 0, "not proven" to 0)
        repeat(cases) { case ->
            val condition = listOf(conditions.random(random), conditions.random(random)).distinct().joinToString(" and ")
            val body = List(random.nextInt(1, 4)) { statements.random(random) }
            val source = spec(condition, body)
            val model = Model(Parser.parse(source))
            if (model.diagnostics.isNotEmpty()) return@repeat
            val rule = model.rules.getValue("Work")
            val answer = Solver.forOneQuestion().use { solver -> RuleBodyQuestions(model, solver).changesWhenFiredAgain(rule).answer }
            when (answer) {
                ConditionAnswer.Proven -> tally.merge("proven", 1, Int::plus)
                is ConditionAnswer.ShownWrong -> tally.merge("shown wrong", 1, Int::plus)
                is ConditionAnswer.NotProven -> {
                    tally.merge("not proven", 1, Int::plus)
                    if (answer.reason is NotProvenReason.FaultInVelle) fail("case $case, seed $seed: ${answer.reason}\n$source")
                }
            }
            if (answer == ConditionAnswer.Proven) checkNoSecondFiringChanges(model, rule, random, case, source)
        }
        println("RepeatTranslationMatchesRuntimeTest answers: $tally")
        assertTrue(tally.getValue("proven") > 10 && tally.getValue("shown wrong") > 10, "too few of each answer to test anything: $tally")
    }

    private fun checkNoSecondFiringChanges(model: Model, rule: RuleDecl, random: Random, case: Int, source: String) {
        repeat(worldsPerCase) {
            val example = randomWorld(random)
            val replayed = Replay.ofRepeat(model, example, rule)
            if (replayed is RepeatReplayed.Confirmed) {
                fail("case $case, seed $seed: proven, but firing again for ${example.describedInWords("Task")} changes ${replayed.change}\n$source")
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
            "tally" to ExampleValue.Of(Value.VNum(random.nextInt(0, 3).toBigDecimal())),
        )
        fields[person] = mapOf("name" to ExampleValue.Of(Value.VText("Ada")))
        repeat(random.nextInt(0, 3)) { index ->
            val note = ExampleRecord("Note", BigInteger.valueOf(10L + index))
            fields[note] = mapOf("task" to ExampleValue.ReferenceTo(task), "kind" to ExampleValue.Of(Value.VText(listOf("a", "b").random(random))))
        }
        return Example(task, fields, null, ZoneOffset.UTC)
    }
}
