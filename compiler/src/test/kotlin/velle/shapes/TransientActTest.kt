package velle.shapes

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `expose transient` (Reference §4, "Transient acts"): the act is an input to the
 * state, not a member of it — V17 isolates it, V18 demands every request get a
 * response, and the runtime removes the instance at its transaction's close.
 */
class TransientActTest {

    private val spec = """
        act Account {
            openingBalance: decimal
            balance: decimal = openingBalance - sum(withdrawals, amount)
        }

        shape Withdrawal {
            account: one Account
            amount: decimal
        }

        shape OverdrawnAccount = Account where balance < 0

        transient act WithdrawRequest {
            account: one Account
            amount: decimal
        }

        never (WithdrawRequest where amount <= 0)

        rule ApplyWithdrawal when (WithdrawRequest where account is not OverdrawnAccount) {
            Withdrawal from { account: account, amount: amount }
        }

        shape WithdrawalRefusal {
            account: one Account
            requestedAmount: decimal
            refusedOn: DateTime
        }

        rule RefuseWithdrawal when (WithdrawRequest where account is OverdrawnAccount) {
            WithdrawalRefusal from { account: account, requestedAmount: amount, refusedOn: now }
        }
    """.trimIndent()

    // ── validation ────────────────────────────────────────────────────────────

    @Test
    fun `a complement-partitioned transient act validates clean`() {
        assertEquals(emptyList(), Validator.validate(spec))
    }

    @Test
    fun `V17 - nothing durable may reference the act`() {
        val src = spec.replace(
            "shape WithdrawalRefusal {\n    account: one Account",
            "shape WithdrawalRefusal {\n    request: one WithdrawRequest\n    account: one Account",
        )
        assertTrue(Validator.validate(src).any { it.code == "V17" }, "got: ${Validator.validate(src)}")
    }

    @Test
    fun `V17 - no expression may read the act`() {
        val src = spec + "\n\nshape PesteredAccount = Account where exists WithdrawRequest for this"
        assertTrue(Validator.validate(src).any { it.code == "V17" }, "got: ${Validator.validate(src)}")
    }

    @Test
    fun `V17 - no tick or after-commit trigger on the act`() {
        val src = spec.replace(
            "rule ApplyWithdrawal when (WithdrawRequest where account is not OverdrawnAccount) {",
            "rule ApplyWithdrawal when (WithdrawRequest where account is not OverdrawnAccount) on commit, Daily {",
        )
        assertTrue(Validator.validate(src).any { it.code == "V17" }, "got: ${Validator.validate(src)}")
    }

    @Test
    fun `V18 - a request no rule answers is an error`() {
        // drop the refusal side: overdrawn accounts' requests are answered by nobody
        val src = spec
            .substringBefore("shape WithdrawalRefusal")
            .trimEnd()
        assertTrue(Validator.validate(src).any { it.code == "V18" }, "got: ${Validator.validate(src)}")
    }

    /** Rung 3: the refusal side is a `never` — pure validation, nothing kept. */
    private val neverSpec = spec
        .substringBefore("shape WithdrawalRefusal")
        .trimEnd() + "\n\nnever (WithdrawRequest where account is OverdrawnAccount)"

    @Test
    fun `V18 - a never over the act counts as the answer`() {
        assertEquals(emptyList(), Validator.validate(neverSpec))
    }

    @Test
    fun `a never over the request reads the account as the request finds it, and a request it refuses commits nothing`() {
        val model = Model(Parser.parse(neverSpec))
        check(Validator.validate(neverSpec).isEmpty())
        val sys = VelleSystem(model)
        sys.scope {
            val acct = (sys.commit("Account", mapOf("openingBalance" to BigDecimal("10"))) as CommitResult.Accepted).id
            assertIs<CommitResult.Accepted>(sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("5"))))
            assertEquals(1, sys.instancesOf("Withdrawal").size)

            // a refusal is read when the request arrives (§21): the account is not
            // overdrawn then, so the request goes through, and its withdrawal
            // overdraws the account
            assertIs<CommitResult.Accepted>(sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("50"))))
            assertEquals(2, sys.instancesOf("Withdrawal").size)

            // the next request finds the account overdrawn
            val refused = sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("1")))
            assertIs<CommitResult.Refused>(refused) // the message is the response
            assertEquals(2, sys.instancesOf("Withdrawal").size) // nothing else moved
            assertEquals(0, sys.instancesOf("WithdrawRequest").size)
        }
    }

    @Test
    fun `a never over the account turns away the request whose withdrawal would overdraw it`() {
        // a constraint binds the transaction as it settles (§21): the withdrawal is made,
        // the account is overdrawn, and the whole transaction is refused
        val constrained = neverSpec + "\n\nnever (Account where balance < 0)"
        assertEquals(emptyList(), Validator.validate(constrained))
        val sys = VelleSystem(Model(Parser.parse(constrained)))
        sys.scope {
            val acct = (sys.commit("Account", mapOf("openingBalance" to BigDecimal("10"))) as CommitResult.Accepted).id
            assertIs<CommitResult.Accepted>(sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("5"))))
            val refused = assertIs<CommitResult.Refused>(sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("50"))))
            assertTrue("Account where balance < 0" in refused.reason, refused.reason)
            assertEquals(1, sys.instancesOf("Withdrawal").size)
        }
    }

    // ── runtime ───────────────────────────────────────────────────────────────

    private fun newSystem(): VelleSystem {
        val model = Model(Parser.parse(spec))
        check(Validator.validate(spec).isEmpty())
        return VelleSystem(model)
    }

    @Test
    fun `the act's consequences persist - the act does not`() {
        val sys = newSystem()
        sys.scope {
            val acct = (sys.commit("Account", mapOf("openingBalance" to BigDecimal("100"))) as CommitResult.Accepted).id

            val r = sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("30")))
            assertIs<CommitResult.Accepted>(r)
            assertEquals(1, sys.instancesOf("Withdrawal").size)
            assertEquals(0, BigDecimal("70").compareTo(sys.get(acct, "balance") as BigDecimal))
            assertEquals(0, sys.instancesOf("WithdrawRequest").size) // an input, not a member

            // drive the account overdrawn (the 80 is applied — at ITS commit the
            // account was still fine, and its own consequence flipping the state
            // does not re-partition it), then a refused request: the refusal
            // (with copied payload) persists; the request still doesn't
            sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("80")))
            assertEquals(2, sys.instancesOf("Withdrawal").size)
            assertEquals(0, sys.instancesOf("WithdrawalRefusal").size)
            sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal("5")))
            assertEquals(1, sys.instancesOf("WithdrawalRefusal").size)
            val refusal = sys.instancesOf("WithdrawalRefusal").single()
            assertEquals(0, BigDecimal("5").compareTo(sys.get(refusal, "requestedAmount") as BigDecimal))
            assertEquals(0, sys.instancesOf("WithdrawRequest").size)
        }
    }

    @Test
    fun `a refused act commits nothing - never enforcement still sees it`() {
        val sys = newSystem()
        sys.scope {
            val acct = (sys.commit("Account", mapOf("openingBalance" to BigDecimal("100"))) as CommitResult.Accepted).id
            val refused = sys.commit("WithdrawRequest", mapOf("account" to acct, "amount" to BigDecimal.ZERO))
            assertIs<CommitResult.Refused>(refused)
            assertEquals(0, sys.instancesOf("Withdrawal").size)
        }
    }
}
