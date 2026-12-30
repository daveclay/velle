package velle.rules

import velle.Diagnostic
import velle.Validator
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * V23 (deleting a record): two rules that one commit sets off, of which one writes a record and the other deletes a
 * record of the same shape, or both delete one, are judged record by record. V23 refuses unless the prover proves that
 * the two records are different, and the message shows the example when the prover has one (Reference §12, "Deletion").
 */
class TwoRulesAtOneCommitByRecordTest {

    private fun deleteDiagnostics(source: String): List<Diagnostic> =
        Validator.validate(source).filter { diagnostic -> diagnostic.code == "V23" }

    private val merge = """
        act Account { owner: text, balance: decimal initially 0 }
        transient act Merge { survivor: one Account, duplicate: one Account }
        rule KeepTotal when Merge {
            survivor.balance = survivor.balance + duplicate.balance
        }
        rule DropDuplicate when Merge { delete duplicate }
    """.trimIndent()

    @Test
    fun `a write and a delete of records a constraint keeps apart compile`() {
        val source = merge + "\nnever (Merge where survivor == duplicate)"
        val refusals = deleteDiagnostics(source)
        assertTrue(refusals.isEmpty(), "expected no V23, got: $refusals")
    }

    @Test
    fun `a write and a delete of records nothing keeps apart are refused with the example`() {
        val refusals = deleteDiagnostics(merge)
        assertTrue(refusals.any { refusal -> "KeepTotal" in refusal.message && "for example" in refusal.message },
            "expected a V23 for KeepTotal and DropDuplicate with an example, got: $refusals")
    }

    private val twoDeleters = """
        act Task { name: text }
        transient act Drop { task: one Task, other: one Task }
        rule DropFirst when Drop { delete task }
        rule DropSecond when Drop { delete other }
    """.trimIndent()

    @Test
    fun `two deletes of records a constraint keeps apart compile`() {
        val source = twoDeleters + "\nnever (Drop where task == other)"
        val refusals = deleteDiagnostics(source)
        assertTrue(refusals.isEmpty(), "expected no V23, got: $refusals")
    }

    @Test
    fun `two deletes of records nothing keeps apart are refused with the example`() {
        val refusals = deleteDiagnostics(twoDeleters)
        assertTrue(refusals.any { refusal -> "DropFirst" in refusal.message && "for example" in refusal.message },
            "expected a V23 for DropFirst and DropSecond with an example, got: $refusals")
    }
}
