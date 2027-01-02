package velle.rules

import velle.Diagnostic
import velle.Validator
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The checks of deleting a record refuse when the prover cannot tell whether a delete is safe: V25, a delete that may
 * make a rule guarded by `not exists` fire again, and V28, a delete that may hand a rule running after the commit a
 * record that is gone. Neither becomes a notice, since the failure of each is a rule acting on a record twice or on
 * a record that no longer exists (Reference §12, §13, §18).
 */
class DeleteRefusedWhenTheProverCannotTellTest {

    private fun refusals(code: String, source: String): List<Diagnostic> =
        Validator.validate(source).filter { diagnostic -> diagnostic.code == code }

    private fun notices(source: String): List<Diagnostic> =
        Validator.advisories(source).filter { diagnostic -> diagnostic.notice }

    /** A purge of a deposit whose act reads `code matches "[0-9]{4,}"`, for which the prover finds no example. */
    private val purgeTheProverCannotJudge = """
        shape Account as act { name: text }
        shape Deposit as act { account: one Account, amount: integer }
        shape LargeDeposit = Deposit where amount > 100
        shape Credit as act { account: one Account }
        rule ApplyLarge when (Account where not exists (LargeDeposit where account == this)) { Credit from { account: this } }
        act Purge { deposit: one Deposit, code: text }
        rule ApplyPurge when (Purge where code matches "[0-9]{4,}") { delete deposit }
    """.trimIndent()

    @Test
    fun `V25 refuses a delete that may make a guarded rule fire again when the prover cannot tell`() {
        val found = refusals("V25", purgeTheProverCannotJudge)
        assertTrue(found.any { refusal -> "cannot prove" in refusal.message && "code matches" in refusal.message },
            "expected a V25 that says why the prover could not tell, got: $found")
        assertTrue(notices(purgeTheProverCannotJudge).none { notice -> "ApplyPurge" in notice.message },
            "expected no notice for the purge")
    }

    /** A drop of a task whose act reads `code matches "[0-9]{4,}"`, beside a rule that reads the leaver after the commit. */
    private val dropTheProverCannotJudge = """
        shape Task as act { name: text, done: boolean initially false }
        shape OpenTask = Task where not done
        act Drop { task: one Task, code: text }
        rule ApplyDrop when (Drop where code matches "[0-9]{4,}") { delete task }
        rule LogExit when leaving OpenTask after commit, Daily {
            ExitLog from { name: name }
        }
        shape ExitLog { name: text }
    """.trimIndent()

    @Test
    fun `V28 refuses a delete that may hand a later rule a record that is gone when the prover cannot tell`() {
        val found = refusals("V28", dropTheProverCannotJudge)
        assertTrue(found.any { refusal -> "cannot prove" in refusal.message && "code matches" in refusal.message },
            "expected a V28 that says why the prover could not tell, got: $found")
    }

    @Test
    fun `V28 refuses with the example when the prover shows the delete reaching a member`() {
        val source = dropTheProverCannotJudge.replace("(Drop where code matches \"[0-9]{4,}\")", "Drop")
        val found = refusals("V28", source)
        assertTrue(found.any { refusal -> "for example" in refusal.message }, "expected a V28 with an example, got: $found")
    }

    @Test
    fun `V28 accepts a delete the prover proves never reaches a member`() {
        val source = dropTheProverCannotJudge.replace("(Drop where code matches \"[0-9]{4,}\")", "(Drop where task.done)")
        val found = refusals("V28", source)
        assertTrue(found.isEmpty(), "expected no V28, got: $found")
    }
}
