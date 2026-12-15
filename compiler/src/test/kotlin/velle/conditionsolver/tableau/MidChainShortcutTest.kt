package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests aimed at the shortcut for a rule that reads a state between commits (`deriveFromStarts` in Refusals.kt). A mid-chain rule is called safe when every start of a
 * transaction that drives the rule is safe. The soundness rests on the closure of `drivenRules`: every way that the rule can fire must go through a start that was analysed.
 * Each test uses a small spec. The account may not go below zero; a withdrawal places a hold, and the rule `Settle` takes the amount off the balance when the hold exists.
 */
class MidChainShortcutTest {
    private fun run(spec: String) = Refusals(Conditions(Model(Parser.parse(spec.trimIndent()))), witness = null).run("chain")

    private fun SpecRefusals.about(rule: String) = findings.filter { it.rule == rule && it.constraint.startsWith("1:") }

    private val base = """
        act Account { balance: integer initially 0 }
        transient act Withdraw { account: one Account
                                 amount: integer }
        shape Hold { account: one Account
                     amount: integer }
        never (Account where balance < 0)
        rule Place when Withdraw { Hold from { account: account, amount: amount } }
    """

    private val settle = "rule Settle when Hold { account.balance = account.balance - amount }"
    private val door = "never (Withdraw where amount > account.balance)"

    @Test
    fun `a break through the mid-chain rule shows in the start and in the rule`() {
        val result = run("$base\n$settle")
        val place = result.about("Place")
        val inRule = result.about("Settle")
        assertTrue(place.isNotEmpty() && place.none { it.kind == RefusalKind.SAFE }, place.map { "${it.kind}" }.toString())
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}" }.toString())
    }

    @Test
    fun `when every start is safe, the mid-chain rule is safe through the shortcut`() {
        val result = run("$base\n$door\n$settle")
        val place = result.about("Place")
        assertTrue(place.isNotEmpty() && place.all { it.kind == RefusalKind.SAFE }, place.map { "${it.kind}: ${it.reason}" }.toString())
        val inRule = result.about("Settle").single()
        assertEquals(RefusalKind.SAFE, inRule.kind, inRule.reason)
        assertTrue(inRule.reason.contains("Every transaction that fires the rule starts with Place"), inRule.reason)
    }

    @Test
    fun `a rule that also fires on a schedule is not safe through the shortcut, and gets its own answer`() {
        val result = run("$base\n$door\nrule Settle when Hold on commit, Hourly { account.balance = account.balance - amount }")
        val inRule = result.about("Settle")
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}: ${it.reason}" }.toString())
        assertTrue(inRule.none { it.reason.contains("Every transaction that fires the rule starts with") })
    }

    @Test
    fun `a rule behind after commit is a start of its own, so the shortcut does not reach the rule`() {
        val result = run("$base\n$door\nrule Settle when Hold after commit { account.balance = account.balance - amount }")
        val inRule = result.about("Settle")
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}: ${it.reason}" }.toString())
    }

    @Test
    fun `a second writer that reads a shape from outside the rules keeps the rule out of the shortcut`() {
        // Nothing creates a Note, so a Note can hold any amount. The rule Carry turns each Note into a Hold, with no refusal at the door in front of it.
        val result = run(
            """
            $base
            $door
            shape Note { account: one Account
                         amount: integer }
            rule Carry when Note { Hold from { account: account, amount: amount } }
            $settle
            """,
        )
        val place = result.about("Place")
        assertTrue(place.isNotEmpty() && place.all { it.kind == RefusalKind.SAFE }, "the start Place alone is safe: " + place.map { "${it.kind}: ${it.reason}" })
        val inRule = result.about("Settle")
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}: ${it.reason}" }.toString())
    }

    @Test
    fun `a second writer that fires on commit and on a schedule keeps the rule out of the shortcut`() {
        // A queued withdrawal is released into a hold at the next tick, when the balance may be lower than it was at the door.
        val result = run(
            """
            $base
            $door
            shape Pending { account: one Account
                            amount: integer }
            rule Queue when Withdraw { Pending from { account: account, amount: amount } }
            rule Release when Pending on commit, Hourly { Hold from { account: account, amount: amount } }
            $settle
            """,
        )
        val inRule = result.about("Settle")
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}: ${it.reason}" }.toString())
    }

    @Test
    fun `a second writer that reads the clock keeps the rule out of the shortcut`() {
        val result = run(
            """
            $base
            $door
            shape Standing { account: one Account
                             amount: integer
                             startsOn: Date }
            rule Due when (Standing where startsOn <= today) on Daily { Hold from { account: account, amount: amount } }
            $settle
            """,
        )
        val inRule = result.about("Settle")
        assertTrue(inRule.isNotEmpty() && inRule.none { it.kind == RefusalKind.SAFE }, inRule.map { "${it.kind}: ${it.reason}" }.toString())
    }
}
