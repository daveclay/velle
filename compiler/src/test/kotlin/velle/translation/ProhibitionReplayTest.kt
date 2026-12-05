package velle.translation

import velle.Model
import velle.Parser
import velle.Value
import java.math.BigDecimal
import java.math.BigInteger
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The replay of an example for a prohibition and a rule's body ([Replay.ofProhibition]), which decides whether
 * checks.md V10 shows an author the example: an example whose records already meet a prohibition taken to hold
 * before the rule fires is refused as not a state the runtime reaches, whichever of its records meets it.
 */
class ProhibitionReplayTest {

    private val model = Model(
        Parser.parse(
            """
            shape Person { nickname: text? }

            shape Task {
                done: boolean
                count: integer
                owner: one Person?
            }

            shape Note {
                task: one Task
                size: integer
            }

            shape Ready = Task where not done

            rule Work when Ready {
                count = count + 1
            }

            never (Task where count > 3)
            never (Note where size < 0)
            never (Person where nickname is none)
            never (Task where count < 0)
            """.trimIndent(),
        ),
    )

    private val countAboveThree = model.nevers[0]
    private val negativeSizes = model.nevers[1]
    private val peopleWithNoNickname = model.nevers[2]
    private val negativeCounts = model.nevers[3]

    private val task = ExampleRecord("Task", BigInteger.ONE)
    private val otherTask = ExampleRecord("Task", BigInteger.valueOf(4L))
    private val note = ExampleRecord("Note", BigInteger.TWO)
    private val person = ExampleRecord("Person", BigInteger.valueOf(3L))

    private fun number(amount: Long): ExampleValue = ExampleValue.Of(Value.VNum(BigDecimal.valueOf(amount)))

    private fun taskFields(count: Long, owner: ExampleRecord? = null): Map<String, ExampleValue> = mapOf(
        "done" to ExampleValue.Of(Value.VBool(false)),
        "count" to number(count),
        "owner" to if (owner == null) ExampleValue.Absent else ExampleValue.ReferenceTo(owner),
    )

    private fun noteFields(size: Long): Map<String, ExampleValue> = mapOf("task" to ExampleValue.ReferenceTo(task), "size" to number(size))

    private fun example(fields: Map<ExampleRecord, Map<String, ExampleValue>>) = Example(task, fields, now = null, zone = ZoneOffset.UTC)

    private fun replayed(example: Example, assumed: List<velle.NeverDecl>): ProhibitionReplayed =
        Replay.ofProhibition(model, example, NeverReplay(model.rules.getValue("Work"), countAboveThree, conditionHeld = true, assumed = assumed))

    @Test
    fun `a firing that breaks the prohibition from records every prohibition allows is confirmed`() {
        val allowedBefore = example(mapOf(task to taskFields(count = 3), note to noteFields(size = 1)))
        assertEquals(ProhibitionReplayed.Confirmed, replayed(allowedBefore, listOf(countAboveThree, negativeSizes)))
    }

    @Test
    fun `another record that already meets a prohibition is not a state the runtime reaches`() {
        val noteForbiddenBefore = example(mapOf(task to taskFields(count = 3), note to noteFields(size = -1)))
        assertIs<ProhibitionReplayed.NotAStateTheRuntimeReaches>(replayed(noteForbiddenBefore, listOf(countAboveThree, negativeSizes)))
    }

    @Test
    fun `another record of the subject's shape that already meets a prohibition is not a state the runtime reaches`() {
        val otherTaskForbiddenBefore = example(mapOf(task to taskFields(count = 3), otherTask to taskFields(count = -1)))
        assertIs<ProhibitionReplayed.NotAStateTheRuntimeReaches>(replayed(otherTaskForbiddenBefore, listOf(countAboveThree, negativeCounts)))
    }

    @Test
    fun `the subject already meeting a prohibition is not a state the runtime reaches`() {
        val subjectForbiddenBefore = example(mapOf(task to taskFields(count = 4)))
        assertIs<ProhibitionReplayed.NotAStateTheRuntimeReaches>(replayed(subjectForbiddenBefore, listOf(countAboveThree)))
    }

    @Test
    fun `a record the example only points at, with no field named, that meets a prohibition is not a state the runtime reaches`() {
        val pointsAtForbiddenPerson = example(mapOf(task to taskFields(count = 3, owner = person)))
        assertIs<ProhibitionReplayed.NotAStateTheRuntimeReaches>(replayed(pointsAtForbiddenPerson, listOf(countAboveThree, peopleWithNoNickname)))
    }

    @Test
    fun `a record the example only points at, that the asked prohibition forbids after the body, is found`() {
        val pointsAtForbiddenPerson = example(mapOf(task to taskFields(count = 1, owner = person)))
        val asked = NeverReplay(model.rules.getValue("Work"), peopleWithNoNickname, conditionHeld = true, assumed = emptyList())
        assertEquals(ProhibitionReplayed.Confirmed, Replay.ofProhibition(model, pointsAtForbiddenPerson, asked))
    }

    private val requestModel = Model(
        Parser.parse(
            """
            act Drug { reorderPoint: integer }

            transient act SetReorderPoint {
                drug: one Drug
                newPoint: integer
            }

            never (SetReorderPoint where newPoint < 0)
            never (Drug where reorderPoint < 0)

            rule ApplyReorderPoint when SetReorderPoint {
                drug.reorderPoint = newPoint
            }
            """.trimIndent(),
        ),
    )

    private val requestsBelowZero = requestModel.nevers[0]
    private val reorderPointsBelowZero = requestModel.nevers[1]

    private val request = ExampleRecord("SetReorderPoint", BigInteger.ONE)
    private val drug = ExampleRecord("Drug", BigInteger.TWO)

    private fun requestReplayed(newPoint: Long, assumed: List<velle.NeverDecl>): ProhibitionReplayed {
        val fields = mapOf(
            request to mapOf("drug" to ExampleValue.ReferenceTo(drug), "newPoint" to number(newPoint)),
            drug to mapOf("reorderPoint" to number(0)),
        )
        val example = Example(request, fields, now = null, zone = ZoneOffset.UTC)
        val asked = NeverReplay(requestModel.rules.getValue("ApplyReorderPoint"), reorderPointsBelowZero, conditionHeld = false, assumed = assumed)
        return Replay.ofProhibition(requestModel, example, asked)
    }

    @Test
    fun `a request that meets a refusal taken to hold is not a state the runtime reaches`() {
        assertIs<ProhibitionReplayed.NotAStateTheRuntimeReaches>(requestReplayed(newPoint = -1, assumed = listOf(reorderPointsBelowZero, requestsBelowZero)))
    }

    @Test
    fun `the same request with no refusal taken to hold breaks the prohibition over the stored record`() {
        assertEquals(ProhibitionReplayed.Confirmed, requestReplayed(newPoint = -1, assumed = listOf(reorderPointsBelowZero)))
    }

    private val enteringModel = Model(
        Parser.parse(
            """
            shape Task { count: integer? }

            shape Note { size: integer? }

            never (Note where size is some and exists (Task where count > 5))
            never (Task where count > 5 and exists (Note where size is some))
            never (Task where count > 100)
            """.trimIndent(),
        ),
    )

    private val enteringNote = ExampleRecord("Note", BigInteger.ONE)
    private val storedTask = ExampleRecord("Task", BigInteger.TWO)

    private fun enteringExample(taskCount: Long) =
        Example(enteringNote, mapOf(enteringNote to mapOf("size" to number(1)), storedTask to mapOf("count" to number(taskCount))), now = null, zone = ZoneOffset.UTC)

    @Test
    fun `a record entering is read with the fields the example gives the other records`() {
        val forbidsTheEnteringNote = enteringModel.nevers[0]
        assertEquals(true, Replay.ofEntering(enteringModel, enteringExample(taskCount = 9), forbidsTheEnteringNote).brokenInEveryOrder)
        assertEquals(false, Replay.ofEntering(enteringModel, enteringExample(taskCount = 2), forbidsTheEnteringNote).brokenInSomeOrder)
    }

    @Test
    fun `a record entering that makes another record forbidden is found`() {
        val forbidsTheStoredTask = enteringModel.nevers[1]
        assertEquals(true, Replay.ofEntering(enteringModel, enteringExample(taskCount = 9), forbidsTheStoredTask).brokenInEveryOrder)
        assertEquals(false, Replay.ofEntering(enteringModel, enteringExample(taskCount = 2), forbidsTheStoredTask).brokenInSomeOrder)
    }

    @Test
    fun `a record entering among records that already meet the prohibition shows nothing`() {
        val forbidsTheStoredTaskAlready = enteringModel.nevers[2]
        assertEquals(false, Replay.ofEntering(enteringModel, enteringExample(taskCount = 200), forbidsTheStoredTaskAlready).brokenInSomeOrder)
    }
}
