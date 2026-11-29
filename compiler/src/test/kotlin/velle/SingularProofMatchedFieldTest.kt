package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V12 reads `(OpenDelinquencyFlag for this)` as one record only while a flag stays with the account it
 * was opened for. The read finds its flag by one field, `account`, and the rule that opens a flag
 * counts the open flags by that field. A rule that sets `account` can put two open flags on one
 * account. A rule that sets any other field of the flag cannot.
 */
class SingularProofMatchedFieldTest {

    /** Delinquency episodes, one open flag per account, with [rules] appended. */
    private fun episodes(
        rules: String,
        accountField: String = "account: one Account",
        resolutionFlag: String = "(OpenDelinquencyFlag for this)",
    ) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
        shape Member { name: text }
        shape DelinquencyFlag { $accountField, reviewer: one Member?, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, reviewer: none, note: "opened" }
        }
        rule CloseDelinquencyEpisode when leaving Delinquent {
            DelinquencyResolution from { flag: $resolutionFlag }
        }
        transient act Correction { flag: one DelinquencyFlag, account: one Account, reviewer: one Member, note: text }
    """.trimIndent() + "\n" + rules.trimIndent()

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.message }

    private fun singularProofMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }

    private fun movedFlagRefusal(reader: String, rule: String, field: String) = listOf(
        "rule '$reader' reads '(OpenDelinquencyFlag for ...)' as one record, but rule '$rule' sets '$field', so an " +
            "'OpenDelinquencyFlag' could be given to a record that already has one; select one with " +
            "'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"
    )

    private fun movedFlagRefusal(rule: String) = movedFlagRefusal("CloseDelinquencyEpisode", rule, "DelinquencyFlag.account")

    @Test
    fun `V12 - a rule setting a reference the read does not find its record by keeps the at-most-one proof`() {
        assertEquals(emptyList(), everyMessage(episodes("rule AssignReviewer when Correction { flag.reviewer = reviewer }")))
    }

    @Test
    fun `V12 - a rule setting a field that is no reference keeps the at-most-one proof`() {
        assertEquals(emptyList(), everyMessage(episodes("rule Renote when Correction { flag.note = note }")))
    }

    @Test
    fun `V12 - a rule setting the reference the read finds its record by breaks the at-most-one proof`() {
        assertEquals(movedFlagRefusal("MoveFlag"), everyMessage(episodes("rule MoveFlag when Correction { flag.account = account }")))
    }

    @Test
    fun `V12 - the reference is set through a path, a collection, a filtered collection, or a for each block`() {
        val merger = "transient act Merger { source: one Account, target: one Account }"
        val moves = listOf(
            "transient act Reversal { resolution: one DelinquencyResolution, account: one Account }\n" +
                "rule MoveFlag when Reversal { resolution.flag.account = account }",
            "$merger\nrule MoveFlag when Merger { source.delinquencyFlags.account = target }",
            "$merger\nrule MoveFlag when Merger { (source.delinquencyFlags where note == \"opened\").account = target }",
            "$merger\nrule MoveFlag when Merger { for each flag in (DelinquencyFlag where account == this.source) { flag.account = target } }",
        )
        for (move in moves) assertEquals(movedFlagRefusal("MoveFlag"), singularProofMessages(episodes(move)), move)
    }

    @Test
    fun `V12 - a rule setting the reference the read finds its record by to none breaks the at-most-one proof`() {
        val release = "rule ReleaseFlag when Correction { flag.account = none }"

        assertEquals(movedFlagRefusal("ReleaseFlag"), singularProofMessages(episodes(release, accountField = "account: one Account?")))
    }

    @Test
    fun `V12 - the read finds its record by the field that takes the record after for, wherever the read is written`() {
        val reads = listOf(
            "rule 'Remind'" to "act Reminder { account: one Account }\n" +
                "rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }\nshape Letter { body: text? }",
            "rule 'Remind'" to "act Reminder { account: one Account }\n" +
                "rule Remind when (Reminder where (OpenDelinquencyFlag for account)?.note == \"opened\") { Letter from { body: \"late\" } }\n" +
                "shape Letter { body: text }",
            "shape 'Reminded'" to "act Reminder { account: one Account }\n" +
                "shape Reminded = Reminder where (OpenDelinquencyFlag for account)?.note == \"opened\"",
            "shape 'Reminder'" to "shape Reminder { account: one Account, body: text? initially (OpenDelinquencyFlag for account)?.note }",
        )
        for ((site, read) in reads) {
            val closing = "latest(DelinquencyFlag where account == this by note)"
            val accepted = episodes("$read\nrule AssignReviewer when Correction { flag.reviewer = reviewer }", resolutionFlag = closing)
            val refused = episodes("$read\nrule MoveFlag when Correction { flag.account = account }", resolutionFlag = closing)

            assertEquals(emptyList(), singularProofMessages(accepted), read)
            assertEquals(
                listOf("$site reads '(OpenDelinquencyFlag for ...)' as one record, but rule 'MoveFlag' sets 'DelinquencyFlag.account', so an " +
                    "'OpenDelinquencyFlag' could be given to a record that already has one; select one with " +
                    "'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"),
                singularProofMessages(refused), read,
            )
        }
    }

    /** One open flag per reviewer: the read finds its flag by `reviewer`, and `account` is the other reference. */
    private fun flagsPerReviewer(rules: String) = """
        shape Account { owner: text }
        act Member { score: decimal }
        act ScoreReport { member: one Member, reported: decimal }
        shape DelinquencyFlag { account: one Account?, reviewer: one Member, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Struggling = Member where score < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordScore when ScoreReport { member.score = reported }
        rule OpenDelinquencyEpisode when (Struggling where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { reviewer: this, account: none, note: "opened" }
        }
        rule CloseDelinquencyEpisode when leaving Struggling {
            DelinquencyResolution from { flag: (OpenDelinquencyFlag for this) }
        }
        transient act Correction { flag: one DelinquencyFlag, account: one Account, reviewer: one Member }
    """.trimIndent() + "\n" + rules

    @Test
    fun `V12 - which reference breaks the proof follows the field the read finds its record by`() {
        assertEquals(emptyList(), everyMessage(flagsPerReviewer("rule MoveFlag when Correction { flag.account = account }")))
        assertEquals(
            movedFlagRefusal("CloseDelinquencyEpisode", "AssignReviewer", "DelinquencyFlag.reviewer"),
            everyMessage(flagsPerReviewer("rule AssignReviewer when Correction { flag.reviewer = reviewer }")),
        )
    }

    /** The flag's account is typed with a union, and the read finds the flag of an account through it. */
    private fun flagsOfHolders(rules: String) = episodes(
        "shape Club { name: text }\nshape Holder = Account or Club\n" +
            "transient act Transfer { flag: one DelinquencyFlag, club: one Club }\n" + rules,
        accountField = "account: one Holder",
    )

    @Test
    fun `V12 - a reference typed with a union is the field the read finds its record by`() {
        assertEquals(emptyList(), singularProofMessages(flagsOfHolders("rule AssignReviewer when Correction { flag.reviewer = reviewer }")))
        assertEquals(movedFlagRefusal("MoveFlag"), singularProofMessages(flagsOfHolders("rule MoveFlag when Transfer { flag.account = club }")))
    }

    /** The flag takes `account` from a shape it shares with other shapes. */
    private fun flagsTakingTheirAccount(rules: String) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
        shape Member { name: text }
        shape Charge { account: one Account, note: text }
        shape DelinquencyFlag is Charge { reviewer: one Member? }
        shape Fee is Charge { amount: decimal }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, reviewer: none, note: "opened" }
        }
        rule CloseDelinquencyEpisode when leaving Delinquent {
            DelinquencyResolution from { flag: (OpenDelinquencyFlag for this) }
        }
        transient act Correction { flag: one DelinquencyFlag, charge: one Charge, account: one Account, reviewer: one Member }
    """.trimIndent() + "\n" + rules

    @Test
    fun `V12 - a reference the flag takes from another shape is the field the read finds its record by`() {
        assertEquals(emptyList(), singularProofMessages(flagsTakingTheirAccount("rule AssignReviewer when Correction { flag.reviewer = reviewer }")))
        assertEquals(
            movedFlagRefusal("MoveFlag"),
            singularProofMessages(flagsTakingTheirAccount("rule MoveFlag when Correction { flag.account = account }")),
        )
    }

    @Test
    fun `V12 - the reference set on a record of the shape the flag takes it from breaks the at-most-one proof`() {
        assertEquals(
            movedFlagRefusal("CloseDelinquencyEpisode", "MoveCharge", "Charge.account"),
            singularProofMessages(flagsTakingTheirAccount("rule MoveCharge when Correction { charge.account = account }")),
        )
    }

    @Test
    fun `V12 - a read that two fields take is refused for a rule setting either reference`() {
        val spec = episodes(
            "rule AssignReviewer when Correction { flag.reviewer = reviewer }",
            accountField = "account: one Account, payer: one Account?",
        )

        assertEquals(
            movedFlagRefusal("CloseDelinquencyEpisode", "AssignReviewer", "DelinquencyFlag.reviewer"),
            singularProofMessages(spec).filter { message -> "AssignReviewer" in message },
        )
    }

    @Test
    fun `V12 - a rule setting a reference the open test reads is refused for that reason alone`() {
        val spec = """
            act Account { balance: decimal }
            act BalanceReport { account: one Account, reported: decimal }
            shape Member { name: text }
            shape DelinquencyFlag { account: one Account, reviewer: one Member?, note: text }
            shape Signoff { member: one Member, note: text }
            shape Delinquent = Account where balance < 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists (Signoff where member == this.reviewer)
            rule RecordBalance when BalanceReport { account.balance = reported }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, reviewer: none, note: "opened" }
            }
            rule CloseDelinquencyEpisode when leaving Delinquent {
                Letter from { body: (OpenDelinquencyFlag for this)?.note }
            }
            shape Letter { body: text? }
            transient act Correction { flag: one DelinquencyFlag, reviewer: one Member }
            rule AssignReviewer when Correction { flag.reviewer = reviewer }
        """.trimIndent()

        assertEquals(
            listOf("rule 'CloseDelinquencyEpisode' reads '(OpenDelinquencyFlag for ...)' as one record, but the compiler cannot see " +
                "that a record is never a member of 'OpenDelinquencyFlag' twice: rule 'AssignReviewer' sets 'DelinquencyFlag.reviewer', " +
                "which the 'not exists' test of 'OpenDelinquencyFlag' reads, so a record that left 'OpenDelinquencyFlag' could join it " +
                "again; select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"),
            singularProofMessages(spec),
        )
    }

    @Test
    fun `V12 - a read by account is accepted where the rule that opens a flag counts the open flags by reviewer`() {
        val spec = """
            act Account { balance: decimal }
            act Member { score: decimal, home: one Account }
            act ScoreReport { member: one Member, reported: decimal }
            shape DelinquencyFlag { account: one Account, reviewer: one Member, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Struggling = Member where score < 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule RecordScore when ScoreReport { member.score = reported }
            rule OpenDelinquencyEpisode when (Struggling where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { reviewer: this, account: home, note: "opened" }
            }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
            shape Letter { body: text? }
        """.trimIndent()

        // two members with one home account each open a flag on it, and the read by account finds two (OQ255)
        assertEquals(emptyList(), everyMessage(spec))
    }

    @Test
    fun `V12 - a resolution given to another flag through the shape it takes its flag from is accepted`() {
        val spec = """
            act Account { balance: decimal }
            act BalanceReport { account: one Account, reported: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape Closing { flag: one DelinquencyFlag?, note: text }
            shape DelinquencyResolution is Closing { resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule RecordBalance when BalanceReport { account.balance = reported }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule CloseDelinquencyEpisode when leaving Delinquent {
                DelinquencyResolution from { flag: (OpenDelinquencyFlag for this), note: "closed" }
            }
            transient act Correction { closing: one Closing, flag: one DelinquencyFlag }
            rule MoveClosing when Correction { closing.flag = flag }
        """.trimIndent()

        // the flag the resolution left is open again beside the one opened since, and
        // `resolution.flag = flag`, written on a DelinquencyResolution, is refused (OQ256)
        assertEquals(emptyList(), everyMessage(spec))
    }
}
