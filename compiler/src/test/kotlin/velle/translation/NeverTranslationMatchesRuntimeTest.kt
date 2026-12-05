package velle.translation

import velle.Model
import velle.Parser
import velle.Value
import velle.solver.Solver
import java.math.BigInteger
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Small prohibitions and rule bodies built at random, each asked whether the rule's firing keeps the prohibition
 * ([NeverQuestions], the question of checks.md V10, V26, and V29), and committed through the real runtime on records
 * built at random (`Replay.ofProhibition`, which applies the mutations `RuleFiring` computes through
 * `CommitProcessor`). The translation must never prove a firing keeps a prohibition when the runtime finds records,
 * allowed by every prohibition taken to hold, that the firing leaves in the forbidden state. The seed is fixed and
 * printed, so a failure is found again by its seed.
 */
class NeverTranslationMatchesRuntimeTest {

    private val seed = 20261130L
    private val cases = 900
    private val worldsPerCase = 40

    private val prohibitions = listOf(
        "Task where count < 0", "Task where count > 3", "Task where done and label is none",
        "Task where count(notes) > 2", "Task where exists (Note where task == this and kind == \"b\")",
        "Note where kind == \"b\"", "Task where sum(notes, size) < 0", "Task where done and not exists Note for this",
        "Note where size < 0", "Note where size > count(task.notes)", "Task where owner is none and done",
        // reads over many records that a delete, a moved note, or a changed field takes a record out of or puts one into
        "Task where count(notes) == 1", "Task where count(Note where task == this and kind == \"b\") > 1",
        "Task where notes is empty and done", "Task where sum(Note where task == this and kind == \"a\", size) > 3",
        "Task where count(notes) > 0 and notes is empty", "Person where this is held and name == \"x\"",
        "Task where done and exists (Note where task == this and size > 2)",
        // a collection that holds a record holds one every prohibition over its shape speaks of, and a limit of one makes two found in it one record
        "Note where task.done", "Note where size > task.count", "Task where notes is not empty and count > 2",
        "Task where count(notes) > 1",
        "Task where exists (Note where task == this and size < 0)", "Person where this is held and name != \"x\"",
        "Pass where person.name == \"x\"",
    )

    private val conditions = listOf(
        "not done", "count < 3", "label is none", "count(notes) < 2", "owner is some", "count >= 0",
        "count(notes) > 0", "notes is empty", "pinned is some", "owner is not held",
        "notes is not empty", "exists (Note where task == this and kind == \"b\")", "exists (Note where task == this and size < 0)",
        "count(Note where task == this and kind == \"a\") >= 1", "owner is held",
    )

    private val statements = listOf(
        "done = true", "done = false", "count = count + 1", "count = count - 1", "count = 0", "count = count(notes)",
        "label = \"x\"", "this.label = none",
        "Note from { task: this, kind: \"a\", size: 1 }", "Note from { task: this, kind: \"b\", size: count }",
        "Note from { task: this, kind: \"a\", size: count(notes) }",
        "owner = (if done then none else owner)",
        "for each note in notes {\n        note.kind = \"a\"\n    }",
        "for each note in notes {\n        delete note\n    }",
        "delete owner", "delete pinned",
        "pinned.kind = \"b\"", "pinned.kind = \"a\"", "pinned.size = 0", "pinned.size = 3", "pinned.task = this",
        "owner.name = \"x\"", "Pass from { person: owner }",
    )

    private fun spec(never: String, assumed: String, condition: String, onSchedule: Boolean, body: List<String>) = """
        shape Person { name: text }
        shape Task {
            done: boolean
            count: integer
            label: text?
            owner: one Person?
            pinned: one Note?
        }
        shape Note {
            task: one Task
            kind: text
            size: integer
        }
        shape Pass { person: one Person }
        never ($never)
        never ($assumed)
        shape Ready = Task where $condition
        rule Work when Ready${if (onSchedule) " on Daily" else ""} {
            ${body.joinToString("\n            ")}
        }
    """.trimIndent()

    @Test
    fun `no firing is proven to keep a prohibition when the runtime finds one it breaks`() {
        println("NeverTranslationMatchesRuntimeTest seed: $seed")
        val random = Random(seed)
        val tally = linkedMapOf("proven" to 0, "shown wrong" to 0, "not proven" to 0)
        repeat(cases) { case ->
            val never = prohibitions.random(random)
            val assumed = (prohibitions - never).random(random)
            val onSchedule = random.nextBoolean()
            val body = List(random.nextInt(1, 4)) { statements.random(random) }
            val source = spec(never, assumed, conditions.random(random), onSchedule, body)
            val model = Model(Parser.parse(source))
            if (model.diagnostics.isNotEmpty()) return@repeat
            val rule = model.rules.getValue("Work")
            val asked = model.nevers[0]
            // a firing with nobody asking may take every prohibition as holding before it; any other, only the one asked
            val held = if (onSchedule) model.nevers.toList() else listOf(asked)
            val moment = if (onSchedule) FiringMoment.NO_CALLER else FiringMoment.ANY
            val answer = Solver.forOneQuestion().use { solver -> NeverQuestions(model, solver).keepsTheProhibition(rule, asked, moment, held).answer }
            tally.merge(nameOf(answer), 1, Int::plus)
            if (answer is ConditionAnswer.NotProven && answer.reason is NotProvenReason.FaultInVelle) fail("case $case, seed $seed: ${answer.reason}\n$source")
            if (answer == ConditionAnswer.Proven) checkNoWorldBreaks(model, NeverReplay(rule, asked, onSchedule, held), random, case, source)
        }
        println("NeverTranslationMatchesRuntimeTest answers: $tally")
        assertTrue(tally.getValue("proven") > 10 && tally.getValue("shown wrong") > 10, "too few of each answer to test anything: $tally")
    }

    private fun nameOf(answer: ConditionAnswer): String = when (answer) {
        ConditionAnswer.Proven -> "proven"
        is ConditionAnswer.ShownWrong -> "shown wrong"
        is ConditionAnswer.NotProven -> "not proven"
    }

    private fun checkNoWorldBreaks(model: Model, asked: NeverReplay, random: Random, case: Int, source: String) {
        repeat(worldsPerCase) {
            val example = randomWorld(random)
            if (Replay.ofProhibition(model, example, asked) == ProhibitionReplayed.Confirmed) {
                fail("case $case, seed $seed: proven, but firing for ${example.describedInWords("Task")} breaks the prohibition\n$source")
            }
        }
    }

    /** Two tasks, a person they may name, who may hold a pass, and up to three notes on them, each field given a value at random. */
    private fun randomWorld(random: Random): Example {
        val task = ExampleRecord("Task", BigInteger.ONE)
        val other = ExampleRecord("Task", BigInteger.valueOf(3L))
        val person = ExampleRecord("Person", BigInteger.TWO)
        val fields = linkedMapOf<ExampleRecord, Map<String, ExampleValue>>()
        for (record in listOf(task, other)) fields[record] = randomTask(random, person)
        fields[person] = mapOf("name" to ExampleValue.Of(Value.VText(listOf("Ada", "x").random(random))))
        if (random.nextBoolean()) fields[ExampleRecord("Pass", BigInteger.valueOf(20L))] = mapOf("person" to ExampleValue.ReferenceTo(person))
        val notes = List(random.nextInt(0, 4)) { index -> ExampleRecord("Note", BigInteger.valueOf(10L + index)) }
        for (note in notes) {
            fields[note] = mapOf(
                "task" to ExampleValue.ReferenceTo(listOf(task, task, other).random(random)),
                "kind" to ExampleValue.Of(Value.VText(listOf("a", "b").random(random))),
                "size" to ExampleValue.Of(Value.VNum(random.nextInt(-1, 4).toBigDecimal())),
            )
        }
        // the task's pinned note, when it has one, is any of the notes, on it or on the other task
        if (notes.isNotEmpty() && random.nextBoolean()) fields[task] = fields.getValue(task) + ("pinned" to ExampleValue.ReferenceTo(notes.random(random)))
        return Example(task, fields, null, ZoneOffset.UTC)
    }

    private fun randomTask(random: Random, person: ExampleRecord): Map<String, ExampleValue> = mapOf(
        "done" to ExampleValue.Of(Value.VBool(random.nextBoolean())),
        "count" to ExampleValue.Of(Value.VNum(random.nextInt(-1, 5).toBigDecimal())),
        "label" to if (random.nextBoolean()) ExampleValue.Absent else ExampleValue.Of(Value.VText("y")),
        "owner" to if (random.nextBoolean()) ExampleValue.Absent else ExampleValue.ReferenceTo(person),
    )
}
