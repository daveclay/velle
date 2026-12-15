package velle.conditionsolver.map

import velle.conditionsolver.tableau.Attention
import velle.conditionsolver.tableau.CheckOutcome
import velle.conditionsolver.tableau.GateAnswer
import velle.conditionsolver.tableau.GateFinding
import velle.conditionsolver.tableau.GateKind
import velle.conditionsolver.tableau.FillAnswer
import velle.conditionsolver.tableau.RequiredFieldFinding
import velle.conditionsolver.tableau.RefusalFinding
import velle.conditionsolver.tableau.RefusedCases
import velle.conditionsolver.tableau.RefusalKind
import velle.conditionsolver.tableau.SpecRefusals
import velle.conditionsolver.tableau.WitnessResult

/** Turns the [SpecRefusals] of a spec into Markdown for the reports folder. */
object RefusalReport {
    private fun cell(s: String) = s.replace("|", "\\|").replace("\n", " ")

    /**
     * True when some "could not tell" finding was cut because a cascade went deeper than the cascade limit. The reasons only exist as text, so the check
     * looks for the words that the tree and the transaction runner use when they stop at the limit.
     */
    fun cutByCascade(r: SpecRefusals) = r.findings.any { it.kind == RefusalKind.COULD_NOT_TELL && "of the cascade, and the" in it.reason }

    /** True when some "could not tell" finding was stopped by the step limit of the witness search, whose reason says "the limit of N steps". */
    fun stoppedBySteps(r: SpecRefusals) = r.findings.any { it.kind == RefusalKind.COULD_NOT_TELL && Regex("the limit of \\d+ steps").containsMatchIn(it.reason) }

    fun summaryLine(r: SpecRefusals) =
        "${r.spec}: ${r.count(RefusalKind.ERROR)} errors, ${r.count(RefusalKind.SCHEDULED_ERROR)} scheduled errors, " +
            "${r.count(Attention.DOOR_GAP)} door refusals with a gap, ${r.count(Attention.MISSING_DOOR_CHECK)} value checks the door could make, " +
            "${r.count(RefusalKind.REFUSED_AT_END) - r.unexpected.size} other inputs refused at transaction end, ${r.count(RefusalKind.COULD_NOT_TELL)} could not tell, " +
            "${r.count(RefusalKind.NEVER_FIRES)} never fire, ${r.count(RefusalKind.SAFE)} safe, " +
            "${r.guaranteed.size} guaranteed constraints, ${r.duplicated.size} duplicated refusals, ${r.allowances.size} constraint allowances, " +
            "${r.secondRecords.size} second-record advisories, ${r.unrefusedPaths.size} unrefused-path advisories, " +
            "${r.count(GateAnswer.ERROR)} gate errors, ${r.count(GateAnswer.COULD_NOT_TELL)} gate could not tell, ${r.count(GateAnswer.SAFE)} gate safe, " +
            "${r.count(FillAnswer.ERROR) + r.count(FillAnswer.SCHEDULED_ERROR)} required-field errors, ${r.count(FillAnswer.REFUSED_AT_END)} required-field refused, ${r.count(FillAnswer.COULD_NOT_TELL)} required-field could not tell, ${r.count(FillAnswer.SAFE)} required-field safe, " +
            "${r.facts.proven.size} facts proven of ${r.facts.tried} tried (${r.facts.millis} ms), ${r.millis} ms" +
            if (r.witnessBounds == null) "" else ", ${r.witnessMillis} ms of witness search"

    /**
     * What the witness search says about a finding. A witness is the proof of an error and an addition to an input refused at the end. A finding that the witness rule
     * turned into "could not tell" shows what the search did, so that the author sees that the checker suspected an error and could not confirm it.
     */
    private fun StringBuilder.witnessOf(f: RefusalFinding) {
        when (val w = f.witnessSearch) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine(
                    if (f.kind == RefusalKind.REFUSED_AT_END) "  Reachable from empty books: a sequence of ${w.length} ${if (w.length == 1) "transaction" else "transactions"}, each run by the concrete run, ends with an input that the constraint refuses at the end (${w.millis} ms):"
                    else "  Witness: a sequence of ${w.length} ${if (w.length == 1) "transaction" else "transactions"} from empty books, each run by the concrete run, reaches a state from which this firing ends forbidden (${w.millis} ms):",
                )
                appendLine()
                appendLine("  ```")
                w.proofLines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> if (f.suspected != null) {
                appendLine()
                appendLine("  The witness search ran for ${w.millis} ms and expanded ${w.states} states. It stopped at ${w.bound}.")
                if (w.unknown.isNotEmpty()) {
                    appendLine("  ${w.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    w.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> if (f.suspected != null) {
                appendLine()
                appendLine("  The witness search could not run: ${w.reason}.")
            }
            null -> {}
        }
    }

    private fun StringBuilder.finding(f: RefusalFinding) {
        appendLine("- **${f.rule}**, through ${f.write}, against ${f.constraint}." + if (f.suspected != null) " The tableau suspected ${if (f.suspected == RefusalKind.SCHEDULED_ERROR) "a scheduled error" else "an error"}, and the witness search found no witness." else "")
        appendLine("  ${f.reason}")
        if (f.kind == RefusalKind.ERROR) witnessOf(f)
        if (f.inputCondition != null) {
            appendLine()
            appendLine(
                if (f.attention == Attention.DOOR_GAP) "  The refused inputs are the inputs for which all of the following hold: the rule is set off, the input passes the refusals of the act that read the same values, and the state after the write is refused."
                else "  The refused inputs are the inputs for which all of the following hold: the rule is set off, and the state after the write is refused. No refusal of the act reads these values.",
            )
            appendLine()
            appendLine("  ```")
            f.inputCondition.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (f.ranges.isNotEmpty()) {
                appendLine()
                appendLine("  Among these inputs, the act fields take these values:")
                appendLine()
                f.ranges.forEach { appendLine("  - $it") }
            }
        }
        if (f.witness != null) {
            appendLine()
            appendLine(
                if (f.kind == RefusalKind.REFUSED_AT_END) "  An example of such an input (the state before the write, with the act and the records that the rule reads):"
                else "  A state that the tableau found (the state before the write, with the act and the records that the rule reads):",
            )
            appendLine()
            appendLine("  ```")
            f.witness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (f.witnessCheck != null || f.runCheck == null) {
                appendLine()
                appendLine("  ${checkLine(f.witnessCheck, refused = true, printedCondition = f.inputCondition != null)}")
            }
            if (f.runCheck != null) {
                appendLine()
                appendLine("  ${runLine(f.runCheck, broken = true)}")
            }
            if (f.kind == RefusalKind.ERROR && f.runReport != null) {
                appendLine()
                appendLine("  The concrete run of the whole transaction on this example:")
                appendLine()
                appendLine("  ```")
                f.runReport.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
        }
        if (f.complementWitness != null) {
            appendLine()
            appendLine("  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):")
            appendLine()
            appendLine("  ```")
            f.complementWitness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (f.complementCheck != null || f.complementRunCheck == null) {
                appendLine()
                appendLine("  ${checkLine(f.complementCheck, refused = false, printedCondition = false)}")
            }
            if (f.complementRunCheck != null) {
                appendLine()
                appendLine("  ${runLine(f.complementRunCheck, broken = false)}")
            }
        }
        casesOf(f.refusedCases)
        if (f.kind != RefusalKind.ERROR) witnessOf(f)
    }

    /**
     * The words that introduce the cases of a finding. A constraint finding refuses an input, a gate finding says when a delete or a write reaches a member, and a required-field
     * finding says when a selection is empty, because a gate does not refuse an input.
     */
    private enum class CaseLead(val subject: String, val some: String, val whole: String, val line: String) {
        REFUSED("The refused inputs", "Some of the refused inputs", "the rule is refused", "refused when"),
        DELETE("The deletes that reach a member", "Some of the deletes that reach a member", "the delete reaches a member", "the delete reaches a member when"),
        WRITE("The writes that reach a member", "Some of the writes that reach a member", "the write reaches a member", "the write reaches a member when"),
        EMPTY("The inputs that leave the selection empty", "Some of the inputs that leave the selection empty", "the selection is empty", "the selection is empty when"),
    }

    /** The most cases that the report prints for one finding. The rest is counted. */
    private const val CASES_SHOWN = 4

    /**
     * The refused inputs of a finding as conditions. The lines say "refused exactly when" only when the search over the branches ended on its own and the evaluator confirmed every case,
     * and say "for example" otherwise. A case that the evaluator did not confirm is never printed.
     */
    private fun StringBuilder.casesOf(c: RefusedCases?, lead: CaseLead = CaseLead.REFUSED) {
        if (c == null || c.cases.isEmpty()) return
        appendLine()
        if (c.complete) appendLine("  ${lead.subject}, in the terms of the spec: ${lead.whole} exactly when one of these holds (`this` is the record that starts the rule, and the books meet every prohibition):")
        else appendLine("  ${lead.some}, in the terms of the spec, for example (the list may be incomplete${c.why?.let { ": $it" } ?: ""}; `this` is the record that starts the rule, and the books meet every prohibition):")
        appendLine()
        c.cases.take(CASES_SHOWN).forEach { appendLine("  - ${lead.line} $it") }
        if (c.cases.size > CASES_SHOWN) appendLine("  - and ${c.cases.size - CASES_SHOWN} more ${if (c.cases.size - CASES_SHOWN == 1) "case" else "cases"}")
        if (c.unconfirmed > 0) appendLine("  ${c.unconfirmed} further ${if (c.unconfirmed == 1) "case was" else "cases were"} left out, because the evaluator did not confirm ${if (c.unconfirmed == 1) "the case" else "them"}.")
    }

    /** A scheduled error: the reason, the path through the consequences, the example, and the concrete run of the whole transaction on the example. */
    private fun StringBuilder.scheduledFinding(f: RefusalFinding) {
        appendLine("- **${f.rule}**, through ${f.write}, against ${f.constraint}.")
        appendLine("  ${f.reason}")
        if (f.witness != null) {
            appendLine()
            appendLine("  An example of the books and of the record that the tick fires the rule for (record #0 is the record):")
            appendLine()
            appendLine("  ```")
            f.witness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
        }
        if (f.runReport != null) {
            appendLine()
            appendLine("  The concrete run of the whole transaction on this example:")
            appendLine()
            appendLine("  ```")
            f.runReport.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
        }
        appendLine()
        appendLine("  ${runLine(f.runCheck)}")
        witnessOf(f)
    }

    /** One sentence that says what the concrete run made of the example of a scheduled error. */
    private fun runLine(check: CheckOutcome?, broken: Boolean = true): String = when (check?.status) {
        null -> "Not checked by the concrete run: the tableau kept no run for this example."
        CheckOutcome.Status.AGREED ->
            if (broken) "Confirmed by the concrete run: the transaction settles with the constraint broken."
            else "Confirmed by the concrete run: the transaction settles without breaking the constraint anew."
        CheckOutcome.Status.DISAGREED -> "The concrete run disagrees with this example: ${check.disagreements.joinToString("; ")}."
        CheckOutcome.Status.UNCHECKED -> "Not confirmed by the concrete run: ${check.unchecked.joinToString("; ")}."
    }

    /** One sentence that says whether the independent evaluator checked the example, and what the evaluator found. */
    private fun checkLine(check: CheckOutcome?, refused: Boolean, printedCondition: Boolean): String = when (check?.status) {
        null -> "Not checked by the evaluator: the tableau kept no check for this example."
        CheckOutcome.Status.AGREED ->
            "Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, " +
                (if (refused) "and after the writes of the rule are applied, the refused state holds" else "and after the writes of the rule are applied, the state is not refused") +
                (if (printedCondition) ", and the example meets the condition printed above." else ".")
        CheckOutcome.Status.DISAGREED ->
            "The evaluator disagrees with this example: ${check.disagreements.joinToString("; ")}."
        CheckOutcome.Status.UNCHECKED ->
            "Not checked by the evaluator: ${check.unchecked.joinToString("; ")}."
    }


    /** The witness of a gate finding, shown as the proof of an error. */
    private fun StringBuilder.gateWitness(f: GateFinding) {
        when (val w = f.search) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine("  Witness: a sequence of ${w.length} ${if (w.length == 1) "transaction" else "transactions"} from empty books, each run by the concrete run, reaches a state in which the rule fires on a member (${w.millis} ms):")
                appendLine()
                appendLine("  ```")
                w.steps.forEachIndexed { i, step -> appendLine("  ${i + 1}. ${step.text}") }
                appendLine("  ${w.steps.size + 1}. ${w.finalStep}")
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> {
                appendLine()
                appendLine("  The witness search ran for ${w.millis} ms and expanded ${w.states} states. It stopped at ${w.bound}.")
                if (w.unknown.isNotEmpty()) {
                    appendLine("  ${w.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    w.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> {
                appendLine()
                appendLine("  The witness search could not run: ${w.reason}.")
            }
            null -> {}
        }
    }

    /** The section about writes that a refinement forbids: `undeletable` and `frozen`. A safe write is only counted. */
    private fun StringBuilder.gateSection(r: SpecRefusals) {
        appendLine()
        appendLine("## Writes that an undeletable or frozen refinement forbids")
        appendLine()
        val shown = r.gates.filter { it.answer != GateAnswer.SAFE }
        val safe = r.gates.size - shown.size
        appendLine(
            "A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) " +
                "of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: " +
                "one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. " +
                "Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. " +
                "When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.",
        )
        appendLine()
        if (r.gates.isEmpty()) { appendLine("This spec has no write that a gate could forbid."); return }
        appendLine("$safe of ${r.gates.size} ${if (r.gates.size == 1) "pair of a write and a gate is" else "pairs of a write and a gate are"} safe.")
        if (safe > 0) {
            appendLine()
            appendLine("| rule | write | refinement | gate | why safe |")
            appendLine("|---|---|---|---|---|")
            for (f in r.gates.filter { it.answer == GateAnswer.SAFE }) appendLine("| ${f.rule} | ${cell(f.write)} | ${f.refinement} | ${if (f.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} | ${cell(f.reason)} |")
        }
        for (f in shown) {
            appendLine()
            val what = if (f.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"
            appendLine("- **${f.rule}**, through ${f.write}, against the $what refinement ${f.refinement}: ${if (f.suspected) "could not tell (a suspected error)" else f.answer.word}.")
            appendLine("  ${f.reason}")
            if (f.example != null) {
                appendLine()
                appendLine("  A state that the tableau found (the state that the firing reads, with the rule's record):")
                appendLine()
                appendLine("  ```")
                f.example.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            casesOf(f.refusedCases, if (f.kind == GateKind.UNDELETABLE) CaseLead.DELETE else CaseLead.WRITE)
            gateWitness(f)
        }
    }


    /** The witness of a required-field finding. */
    private fun StringBuilder.fillWitness(f: RequiredFieldFinding) {
        when (val w = f.search) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine("  Reachable from empty books: a sequence of ${w.length} ${if (w.length == 1) "transaction" else "transactions"}, each run by the concrete run, ends with a firing that gives the required field an absent value (${w.millis} ms):")
                appendLine()
                appendLine("  ```")
                w.proofLines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> if (f.suspected != null) {
                appendLine()
                appendLine("  The witness search ran for ${w.millis} ms and expanded ${w.states} states. It stopped at ${w.bound}.")
                if (w.unknown.isNotEmpty()) {
                    appendLine("  ${w.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    w.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> if (f.suspected != null) {
                appendLine()
                appendLine("  The witness search could not run: ${w.reason}.")
            }
            null -> {}
        }
    }

    /** The section about required fields that a selection may leave empty. A safe fill is only listed in a table. */
    private fun StringBuilder.fillSection(r: SpecRefusals) {
        appendLine()
        appendLine("## Required fields that a selection may leave empty")
        appendLine()
        appendLine(
            "A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. " +
                "When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). " +
                "A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. " +
                "The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, " +
                "with the prohibitions and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. " +
                "Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, \"the act can come back refused\". " +
                "An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is \"could not tell\".",
        )
        appendLine()
        if (r.fills.isEmpty()) { appendLine("This spec has no required field that a rule fills with a selection."); return }
        val safe = r.fills.filter { it.answer == FillAnswer.SAFE }
        appendLine("${safe.size} of ${r.fills.size} ${if (r.fills.size == 1) "fill is" else "fills are"} safe.")
        if (safe.isNotEmpty()) {
            appendLine()
            appendLine("| rule | field | how the rule fills the field | why safe |")
            appendLine("|---|---|---|---|")
            for (f in safe) appendLine("| ${f.rule} | ${cell(f.field)} | ${cell(f.text)} | ${cell(f.reason)} |")
        }
        for (f in r.fills.filter { it.answer != FillAnswer.SAFE }) {
            appendLine()
            appendLine("- **${f.rule}**, field ${f.field} (${f.text}): ${if (f.suspected != null) "could not tell (suspected: ${f.suspected.word})" else f.answer.word}.")
            appendLine("  ${f.reason}")
            if (f.example != null) {
                appendLine()
                appendLine("  A state that the tableau found (the state that the firing reads, with the rule's record):")
                appendLine()
                appendLine("  ```")
                f.example.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            casesOf(f.refusedCases, CaseLead.EMPTY)
            fillWitness(f)
        }
    }

    /** The sections about inputs that are refused when the transaction ends. The list of inputs that depend on the books appears only when [allInputs] is set. */
    private fun StringBuilder.refusedAtEnd(r: SpecRefusals, allInputs: Boolean) {
        val gaps = r.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention == Attention.DOOR_GAP }
        val missing = r.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention == Attention.MISSING_DOOR_CHECK }
        val rest = r.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention != Attention.DOOR_GAP && it.attention != Attention.MISSING_DOOR_CHECK }
        appendLine()
        appendLine("## Inputs that the door check leaves to the end of the transaction: a refusal with a gap")
        appendLine()
        if (gaps.isEmpty()) appendLine("None.") else {
            appendLine(
                "For each case below, the act that sets off the rule has a refusal that reads at least one value that the refused configuration reads, " +
                    "and some input passes every refusal of the act and is still refused by the constraint when the transaction ends. " +
                    "The refusal at the door and the constraint do not cover the same values. The author may want the refusal to cover the whole range that the constraint refuses, or may want the constraint to decide. These cases are not errors.",
            )
            appendLine()
            gaps.forEach { finding(it) }
        }
        appendLine()
        appendLine("## Inputs that the door check leaves to the end of the transaction: a value check that the door could make")
        appendLine()
        if (missing.isEmpty()) appendLine("None.") else {
            appendLine(
                "For each case below, no refusal of the act reads the values that the refused configuration reads, and the refused configuration depends only on fields of the act and on literals. " +
                    "The door could decide the answer from the input alone, so the input travels through the rules and is refused when the transaction ends. " +
                    "The author may want a refusal at the door, which gives a clean answer instead of a rollback. These cases are not errors.",
            )
            appendLine()
            missing.forEach { finding(it) }
        }
        appendLine()
        appendLine("## Inputs refused when the transaction ends because of the books")
        appendLine()
        when {
            rest.isEmpty() -> appendLine("None.")
            allInputs -> {
                appendLine(
                    "Each input described below is refused when the transaction ends, by the named constraint, instead of at the door. The refusal depends on the books (a key, a count, a held reference, a field of another record, or the clock), " +
                        "so the door cannot decide the answer from the input alone. Other inputs that set off the same rule succeed, unless the text says that the tableau could not tell. These cases are not errors.",
                )
                appendLine()
                rest.forEach { finding(it) }
            }
            else -> appendLine("${rest.size} ${if (rest.size == 1) "case is" else "cases are"} not listed, because the refusal depends on the books and the door cannot decide the answer from the input alone. Run the command with `--all-inputs` to list ${if (rest.size == 1) "the case" else "the cases"}.")
        }
    }

    fun markdown(r: SpecRefusals, allInputs: Boolean = false): String = buildString {
        appendLine("# Refusals: ${r.spec}")
        appendLine()
        appendLine(
            "A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. " +
                "A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, " +
                "and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. " +
                "A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. " +
                "For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. " +
                "The first question is whether the state that the rule writes can meet the forbidden configuration. " +
                "When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. " +
                "A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: " +
                "every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. " +
                "When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. " +
                "The report lists two kinds by default, because the author may not have seen them coming. " +
                "In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. " +
                "In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. " +
                "Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. " +
                "Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.",
        )
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| answer | questions |")
        appendLine("|---|---|")
        for (k in RefusalKind.entries) {
            if (k == RefusalKind.REFUSED_AT_END) {
                appendLine("| inputs refused at transaction end: door refusal with a gap | ${r.count(Attention.DOOR_GAP)} |")
                appendLine("| inputs refused at transaction end: value check that the door could make | ${r.count(Attention.MISSING_DOOR_CHECK)} |")
                appendLine("| inputs refused at transaction end: depend on the books | ${r.count(RefusalKind.REFUSED_AT_END) - r.unexpected.size} |")
            } else if (k != RefusalKind.SCHEDULED_ERROR || r.count(k) > 0) appendLine("| ${k.word} | ${r.count(k)} |")
        }
        appendLine("| writes against undeletable and frozen: error | ${r.count(GateAnswer.ERROR)} |")
        appendLine("| writes against undeletable and frozen: could not tell | ${r.count(GateAnswer.COULD_NOT_TELL)} |")
        appendLine("| writes against undeletable and frozen: safe | ${r.count(GateAnswer.SAFE)} |")
        appendLine("| required fields given an empty selection: error | ${r.count(FillAnswer.ERROR) + r.count(FillAnswer.SCHEDULED_ERROR)} |")
        appendLine("| required fields given an empty selection: the act can come back refused | ${r.count(FillAnswer.REFUSED_AT_END)} |")
        appendLine("| required fields given an empty selection: could not tell | ${r.count(FillAnswer.COULD_NOT_TELL)} |")
        appendLine("| required fields given an empty selection: safe | ${r.count(FillAnswer.SAFE)} |")
        appendLine()
        appendLine("The tableau took ${r.millis} ms." + if (r.witnessBounds == null) "" else " The witness searches added ${r.witnessMillis} ms (at most ${r.witnessBounds.maxSteps} steps and ${r.witnessBounds.millis / 1000} seconds for each search).")
        val suspected = r.findings.filter { it.suspected != null }
        if (r.witnessBounds != null) {
            appendLine()
            appendLine(
                "The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. " +
                    "The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes \"could not tell\", with the reason that stopped the search. " +
                    if (suspected.isEmpty()) "No finding of this spec was turned into \"could not tell\" in this way." else "${suspected.size} ${if (suspected.size == 1) "finding was" else "findings were"} turned into \"could not tell\" in this way, and ${if (suspected.size == 1) "is" else "are"} listed under \"Could not tell\".",
            )
        }
        for ((kind, title, intro) in listOf<Triple<RefusalKind, String, String>>(
            Triple(RefusalKind.ERROR, "Errors", "For each rule below, every firing ends its transaction in a state that a constraint refuses, on every path through the consequences that the tableau followed, and no rule that may still be waiting to run in the same transaction moves what the constraint reads, so the rule can never succeed. Each error also has a witness: a sequence of transactions from empty books that reaches a firing of the rule, so the error is not a state that no act can produce."),
            Triple(
                RefusalKind.SCHEDULED_ERROR, "Scheduled rules: a firing can end in a forbidden state",
                "A rule that names a schedule is fired by a tick with nobody waiting for the answer, and a refused firing comes back at every tick until someone fixes the record or the spec. " +
                    "So the report holds such a rule to the strict test: the rule is an error as soon as one firing can end the transaction in a state that a constraint forbids. " +
                    "The transaction of a tick is the firing of the rule for a record that meets the condition of the rule on settled books (every constraint holds), plus every consequence that fires on commit, depth first, until nothing fires. " +
                    "Only the settled end state counts. Each case below has an example from the tableau and a concrete run of the whole transaction on that example, made without the tableau. " +
                    "The books of an example meet the shapes and the prohibitions and nothing more, so an example may hold a state that no act and no rule can produce.",
            ),
            Triple(RefusalKind.COULD_NOT_TELL, "Could not tell", "For each rule below, the checker could not decide, and the reason says what stopped the checker. A rule that the tableau suspected of an error, and for which the witness search found no witness, is listed here with the reason that stopped the search."),
            Triple(RefusalKind.NEVER_FIRES, "Rules that can never fire", "For each rule below, the trigger can never hold, so the rule never fires. This is a different finding from an error."),
        )) {
            if (kind == RefusalKind.COULD_NOT_TELL) refusedAtEnd(r, allInputs)
            appendLine()
            appendLine("## $title")
            appendLine()
            val list = r.findings.filter { it.kind == kind }
            if (list.isEmpty()) appendLine("None.") else {
                appendLine(intro)
                appendLine()
                list.forEach { if (kind == RefusalKind.SCHEDULED_ERROR) scheduledFinding(it) else finding(it) }
            }
        }
        gateSection(r)
        fillSection(r)
        appendLine()
        appendLine("## Safe")
        appendLine()
        val safe = r.findings.filter { it.kind == RefusalKind.SAFE }
        if (safe.isEmpty()) appendLine("None.") else {
            appendLine("For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.")
            appendLine()
            appendLine("| rule | constraint | write | state read |")
            appendLine("|---|---|---|---|")
            for (f in safe) appendLine("| ${f.rule} | ${cell(f.constraint)} | ${cell(f.write)} | ${f.readState} |")
        }
        appendLine()
        appendLine("## Bounds proven from the rules")
        appendLine()
        if (r.bounds.proven.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, " +
                    "although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, " +
                    "and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. " +
                    "The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. " +
                    "A bound that is proven late may rest on a bound that is proven earlier.",
            )
            for (p in r.bounds.proven) {
                appendLine()
                appendLine("- **${p.text}**" + if (p.pass > 1) " (proven in pass ${p.pass}, using the bounds proven before)" else "")
                p.creators.forEach { appendLine("  - Creator: $it.") }
                p.writers.forEach { appendLine("  - Writer: $it.") }
            }
        }
        val failed = r.bounds.unproven.filter { it.fromStartingValue }
        if (failed.isNotEmpty()) {
            appendLine()
            appendLine("Fields that start at a constant, where the bound at the constant was tried and not proven (${r.bounds.unproven.count { !it.bound.side.strict }} candidates in all were not proven):")
            appendLine()
            for (u in failed) appendLine("- ${u.bound.text}: ${u.reason}.")
        }
        appendLine()
        appendLine("## Facts proven from the rules")
        appendLine()
        val facts = r.facts
        if (facts.tried == 0) appendLine("None. No answer was left that a fact about the books could change.") else {
            appendLine(
                "A fact is a prohibition that no constraint of the spec states and that the rules keep together, such as \"a delinquent member holds an open flag\". The checker looked for such facts " +
                    "because some answers above could not be made safe, and it tried ${facts.tried} ${if (facts.tried == 1) "candidate" else "candidates"} (${facts.millis} ms). A candidate is proven by induction over transactions: empty books meet the candidate, " +
                    "and, when the settled books at the start of a transaction meet every real prohibition and every candidate that is left, every way that a transaction can start (an act that arrives, a tick, an `after commit` firing), " +
                    "with the whole tree of consequences that the start sets off, ends outside the forbidden configuration of the candidate. A transaction that ends by breaking a candidate is not rolled back, so the proof may not assume the candidates at the end. " +
                    "The candidates are proven together: a round drops every candidate with a start that can end forbidden, or that the tableau could not decide, and the rounds repeat until none is dropped. " +
                    "The answers above use each proven fact as a fact about the settled books, in the same way as a prohibition. A fact that is marked \"every commit\" is also kept by the single commit of every rule, so the questions about a rule that reads a state between commits use that fact too. " +
                    "The map and the advisories never use a fact.",
            )
            facts.stoppedBy?.let { appendLine(); appendLine("The search stopped at $it, so candidates may be missing.") }
            if (facts.proven.isEmpty()) { appendLine(); appendLine("No candidate was proven.") }
            for (p in facts.proven) {
                appendLine()
                appendLine("- **${p.text}**" + if (p.everyCommit) " (every commit keeps the fact)" else " (kept by every transaction; may be broken between commits)")
                p.reasons.forEach { appendLine("  - $it") }
            }
            if (facts.unproven.isNotEmpty()) {
                appendLine()
                appendLine("Candidates that were tried and not proven:")
                appendLine()
                for (u in facts.unproven) appendLine("- ${u.invariant.text}: ${u.reason}")
            }
        }
        appendLine()
        appendLine("## Advisory: constraints that the rules already guarantee")
        appendLine()
        if (r.guaranteed.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each constraint below holds in every settled state because of the rules alone. Every rule that creates a record of the constrained shape " +
                    "gives the new record values outside the forbidden configuration, and every other write that can move the constraint keeps the record " +
                    "outside the forbidden configuration. The proof never used the constraint itself as a fact about the state after a write. " +
                    "A redundant constraint is not an error. The constraint still keeps the promise if a later change to the rules breaks the guarantee, and the constraint tells a reader of the spec what the author intends. " +
                    "The proof may rest on a refusal at the door, as on every other prohibition that holds before the write, so a constraint and the refusal that the constraint rests on should not both be removed.",
            )
            for (g in r.guaranteed) {
                appendLine()
                appendLine("- **${g.constraint}**")
                appendLine("  Records are created by ${g.creators.joinToString(", ")}.")
                g.steps.forEach { appendLine("  - $it") }
            }
        }
        appendLine()
        appendLine("## Advisory: refusals that duplicate a constraint")
        appendLine()
        if (r.duplicated.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each refusal below turns away only acts that would end in a refused state anyway. For each act that breaks the refusal, the named rule runs when " +
                    "the act arrives, the rule writes a state that the named constraint refuses, and no rule repairs the state, so the transaction would roll back. " +
                    "Keeping the refusal can still be good style, because a refusal at the door gives a clean answer instead of a rollback. " +
                    "The refusal may be the very guard that a guaranteed constraint above rests on, so the refusal and that constraint should not both be removed.",
            )
            for (d in r.duplicated) {
                appendLine()
                appendLine("- **${d.refusal}** over the act ${d.act}: the rule ${d.rule}, through ${d.write}, breaks the constraint ${d.constraint}.")
            }
        }
        appendLine()
        appendLine("## Advisory: what a constraint allows")
        appendLine()
        if (r.allowances.isEmpty()) appendLine("None.") else {
            appendLine(
                "For each shape or refinement that a prohibition names, the tableau asked, in the state between transactions with every prohibition of the spec assumed, whether any record of the shape can exist, " +
                    "and whether two different records of the shape can exist at the same time. When the answer is no, the constraint that causes the answer is named, found by asking again with that constraint alone, " +
                    "or the smallest combination of constraints when no single constraint causes the answer. The report stays quiet when the limit is written in plain words, as in `never (S where count(S) > 1)`. " +
                    "A limit that the spelling of a constraint hides can be a slip, for example a comparison that should have been an equality, so the author may want to check that the limit is the one that the spec means. " +
                    "This is not an error, and no finding above depends on it.",
            )
            for (a in r.allowances) {
                appendLine()
                appendLine("- **${a.sentence}**")
                a.constraints.forEach { appendLine("  - $it") }
            }
        }
        appendLine()
        appendLine("## Advisory: a rule that can create a second record for the same member")
        appendLine()
        if (r.secondRecords.isEmpty()) appendLine("None.") else {
            appendLine(
                "A rule that reacts to a record entering a shape, and creates a record that links back to the member with `this`, runs again when the member leaves the shape and enters the shape again. " +
                    "Each advisory below rests on a witness: a sequence of transactions from empty books, run by the independent evaluator, in which the rule fires for a member that already has such a record and creates another. " +
                    "The advisory is not an error. Some specs want one record for each time that the member enters the shape.",
            )
            for (a in r.secondRecords) {
                appendLine()
                appendLine("- **Advisory: ${a.sentence}**")
                a.witness.proofLines().forEach { appendLine("  - $it") }
                appendLine("  ${a.suggestion}")
            }
        }
        appendLine()
        appendLine("## Advisory: a refusal on one act that another path to the same state lacks")
        appendLine()
        if (r.unrefusedPaths.isEmpty()) appendLine("None.") else {
            appendLine(
                "A refusal on an act keeps a state out of the books only for the changes that the act makes. When a rule of the act copies a field of the act into a record, and another act can lead to a record in the same state, " +
                    "the refusal does not cover that other path. Each advisory below rests on a witness: a sequence of transactions from empty books, run by the independent evaluator, " +
                    "that ends with a record in the state that the refusal turns away, in a transaction that the refused act did not start. The advisory is not an error. The other path may be meant.",
            )
            for (a in r.unrefusedPaths) {
                appendLine()
                appendLine("- **Advisory: ${a.sentence}**")
                a.witness.proofLines().forEach { appendLine("  - $it") }
                appendLine("  ${a.suggestion}")
            }
        }
        appendLine()
        appendLine("## Advisories that the tableau could not decide")
        appendLine()
        if (r.notes.isEmpty()) appendLine("None.") else {
            appendLine("No advisory is reported for the cases below, because the tableau could not tell.")
            appendLine()
            for (n in r.notes) appendLine("- ${n.subject}: ${n.why}")
        }
        appendLine()
        appendLine("## Constraints that the tableau cannot read")
        appendLine()
        if (r.unreadable.isEmpty()) appendLine("None.") else {
            appendLine("No question was asked about these constraints.")
            appendLine()
            for (s in r.unreadable) appendLine("- ${s.index}: ${s.written}. Left out because ${s.reason}.")
        }
    }.trimEnd()

    fun index(results: List<SpecRefusals>, notLoaded: List<String> = emptyList(), suffix: String = ""): String = buildString {
        appendLine("# Refusals in the examples")
        appendLine()
        appendLine(
            "Each spec was read for the rules that can leave a state that a constraint refuses at the end of a transaction. " +
                "A spec is invalid only when the spec contradicts itself whatever the input, so an error is a rule for which every firing ends its transaction in a refused state. " +
                "The question follows the rule's own write and one level of the consequences that the commit sets off, and judges the state at the end of the transaction. " +
                "The tableau claims an error only when no rule that may still be waiting to run in the same transaction moves what the constraint reads; otherwise the finding is \"could not tell\" and names those rules. " +
                "The next column counts the scheduled errors: a rule that names a schedule is held to the strict test, so the rule is an error as soon as one firing, with the consequences that fire in the same transaction, can end in a forbidden state. " +
                "The next two columns count the questions for which some input is refused when the transaction ends instead of at the door, and the door check leaves those inputs to the end: " +
                "a refusal of the act that has a gap, and a value check that the door could make from the input alone. These are the cases that the author may not have seen coming, and they are not errors. " +
                "The column after those counts the other inputs that are refused at the end, which depend on the books and are listed only with `--all-inputs`. " +
                "\"Could not tell\" means that the written state has a form that the tableau does not follow yet, or that the tableau stopped. " +
                "\"Never fires\" counts the rules whose trigger can never hold. " +
                "The next five columns count advisories, which are not errors: a constraint that the rules already guarantee, a refusal at the door that duplicates a constraint, a constraint that allows at most one record of a shape (or forbids every record) without saying so in plain words, " +
                "a rule that can create a second record for the same member, and a refusal on one act that another path to the same state lacks (the last two rest on a witness and are quiet with `--no-witness`). " +
                "The two columns after those count the writes that an `undeletable` or `frozen` refinement forbids: an error when the witness search found a sequence of transactions from empty books in which the rule fires on a member, and could not tell when the tableau suspects such a firing and no witness was found. " +
                "The last two columns give the time of the tableau and the time that the witness searches added. An error or a scheduled error is counted only when a witness search found a sequence of transactions from empty books that reaches the firing, " +
                "and every other such finding is counted under \"could not tell\".",
        )
        appendLine()
        appendLine("| spec | errors | scheduled errors | door refusal with a gap | value check the door could make | other inputs refused at transaction end | could not tell | never fires | safe | guaranteed constraints | duplicated refusals | constraint allowances | second-record advisories | unrefused-path advisories | gate errors | gate could not tell | required-field errors | required-field refused | required-field could not tell | ms | witness ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        for (r in results) {
            appendLine("| [${r.spec}](refusals-${r.spec}$suffix.md) | ${r.count(RefusalKind.ERROR)} | ${r.count(RefusalKind.SCHEDULED_ERROR)} | ${r.count(Attention.DOOR_GAP)} | ${r.count(Attention.MISSING_DOOR_CHECK)} | ${r.count(RefusalKind.REFUSED_AT_END) - r.unexpected.size} | ${r.count(RefusalKind.COULD_NOT_TELL)} | ${r.count(RefusalKind.NEVER_FIRES)} | ${r.count(RefusalKind.SAFE)} | ${r.guaranteed.size} | ${r.duplicated.size} | ${r.allowances.size} | ${r.secondRecords.size} | ${r.unrefusedPaths.size} | ${r.count(GateAnswer.ERROR)} | ${r.count(GateAnswer.COULD_NOT_TELL)} | ${r.count(FillAnswer.ERROR) + r.count(FillAnswer.SCHEDULED_ERROR)} | ${r.count(FillAnswer.REFUSED_AT_END)} | ${r.count(FillAnswer.COULD_NOT_TELL)} | ${r.millis} | ${r.witnessMillis} |")
        }
        fun total(k: RefusalKind) = results.sumOf { it.count(k) }
        appendLine("| total | ${total(RefusalKind.ERROR)} | ${total(RefusalKind.SCHEDULED_ERROR)} | ${results.sumOf { it.count(Attention.DOOR_GAP) }} | ${results.sumOf { it.count(Attention.MISSING_DOOR_CHECK) }} | ${total(RefusalKind.REFUSED_AT_END) - results.sumOf { it.unexpected.size }} | ${total(RefusalKind.COULD_NOT_TELL)} | ${total(RefusalKind.NEVER_FIRES)} | ${total(RefusalKind.SAFE)} | ${results.sumOf { it.guaranteed.size }} | ${results.sumOf { it.duplicated.size }} | ${results.sumOf { it.allowances.size }} | ${results.sumOf { it.secondRecords.size }} | ${results.sumOf { it.unrefusedPaths.size }} | ${results.sumOf { r -> r.count(GateAnswer.ERROR) }} | ${results.sumOf { r -> r.count(GateAnswer.COULD_NOT_TELL) }} | ${results.sumOf { r -> r.count(FillAnswer.ERROR) + r.count(FillAnswer.SCHEDULED_ERROR) }} | ${results.sumOf { r -> r.count(FillAnswer.REFUSED_AT_END) }} | ${results.sumOf { r -> r.count(FillAnswer.COULD_NOT_TELL) }} | ${results.sumOf { it.millis }} | ${results.sumOf { it.witnessMillis }} |")
        val errors = results.flatMap { r -> r.findings.filter { it.kind == RefusalKind.ERROR }.map { r.spec to it } }
        appendLine()
        appendLine("## Every error (every firing is refused)")
        appendLine()
        if (errors.isEmpty()) appendLine("None.")
        for ((spec, f) in errors) appendLine("- $spec: the rule ${f.rule} against ${f.constraint}.")
        val scheduled = results.flatMap { r -> r.findings.filter { it.kind == RefusalKind.SCHEDULED_ERROR }.map { r.spec to it } }
        val gateErrors = results.flatMap { r -> r.gates.filter { it.answer == GateAnswer.ERROR }.map { r.spec to it } }
        appendLine()
        appendLine("## Every write that an undeletable or frozen refinement forbids (one firing meets a member, with a witness)")
        appendLine()
        if (gateErrors.isEmpty()) appendLine("None.")
        for ((spec, f) in gateErrors) appendLine("- $spec: the rule ${f.rule}, through ${f.write}, against ${if (f.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} ${f.refinement}.")
        val gateSuspected = results.flatMap { r -> r.gates.filter { it.answer == GateAnswer.COULD_NOT_TELL }.map { r.spec to it } }
        appendLine()
        appendLine("## Every write against undeletable or frozen that could not be told (suspected, no witness)")
        appendLine()
        if (gateSuspected.isEmpty()) appendLine("None.")
        for ((spec, f) in gateSuspected) appendLine("- $spec: the rule ${f.rule}, through ${f.write}, against ${if (f.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} ${f.refinement}.")
        val fillAnswers = results.flatMap { r -> r.fills.filter { it.answer != FillAnswer.SAFE }.map { r.spec to it } }
        appendLine()
        appendLine("## Every required field that a selection may leave empty (not safe)")
        appendLine()
        if (fillAnswers.isEmpty()) appendLine("None.")
        for ((spec, f) in fillAnswers) appendLine("- $spec: the rule ${f.rule}, field ${f.field}: ${if (f.suspected != null) "could not tell (suspected: ${f.suspected.word})" else f.answer.word}.")
        appendLine()
        appendLine("## Every scheduled error (one firing can end in a forbidden state)")
        appendLine()
        if (scheduled.isEmpty()) appendLine("None.")
        for ((spec, f) in scheduled) {
            val run = when (f.runCheck?.status) {
                CheckOutcome.Status.AGREED -> "confirmed by the concrete run"
                CheckOutcome.Status.DISAGREED -> "the concrete run disagrees"
                CheckOutcome.Status.UNCHECKED -> "not confirmed by the concrete run"
                null -> "no concrete run"
            }
            appendLine("- $spec: the rule ${f.rule} against ${f.constraint} ($run).")
        }
        appendLine()
        appendLine("## Every input that the door check leaves to the end of the transaction")
        appendLine()
        val unexpected = results.flatMap { r -> r.unexpected.map { r.spec to it } }
        if (unexpected.isEmpty()) appendLine("None.")
        for ((spec, f) in unexpected) {
            val range = if (f.ranges.isEmpty()) "" else " (${f.ranges.joinToString("; ")})"
            appendLine("- $spec, ${if (f.attention == Attention.DOOR_GAP) "a refusal with a gap" else "a value check that the door could make"}: the rule ${f.rule} against ${f.constraint}$range.")
        }
        appendLine()
        appendLine("## Every advisory")
        appendLine()
        val advisories = results.flatMap { r ->
            r.guaranteed.map { "- ${r.spec}: the rules already guarantee ${it.constraint}." } +
                r.duplicated.map { "- ${r.spec}: the refusal ${it.refusal} duplicates the constraint ${it.constraint}, through the rule ${it.rule}." } +
                r.allowances.map { "- ${r.spec}: ${it.sentence}" } +
                r.secondRecords.map { "- ${r.spec}: ${it.sentence}" } +
                r.unrefusedPaths.map { "- ${r.spec}: ${it.sentence}" }
        }
        if (advisories.isEmpty()) appendLine("None.") else advisories.forEach { appendLine(it) }
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}
