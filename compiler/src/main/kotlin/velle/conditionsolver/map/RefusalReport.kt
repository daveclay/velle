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
    private fun cell(text: String) = text.replace("|", "\\|").replace("\n", " ")

    /**
     * True when some "could not tell" finding was cut because a cascade went deeper than the cascade limit. The reasons only exist as text, so the check
     * looks for the words that the tree and the transaction runner use when they stop at the limit.
     */
    fun cutByCascade(refusals: SpecRefusals) = refusals.findings.any { it.kind == RefusalKind.COULD_NOT_TELL && "of the cascade, and the" in it.reason }

    /** True when some "could not tell" finding was stopped by the step limit of the witness search, whose reason says "the limit of N steps". */
    fun stoppedBySteps(refusals: SpecRefusals) = refusals.findings.any { it.kind == RefusalKind.COULD_NOT_TELL && Regex("the limit of \\d+ steps").containsMatchIn(it.reason) }

    fun summaryLine(refusals: SpecRefusals) =
        "${refusals.spec}: ${refusals.count(RefusalKind.ERROR)} errors, ${refusals.count(RefusalKind.SCHEDULED_ERROR)} scheduled errors, " +
            "${refusals.count(Attention.DOOR_GAP)} door refusals with a gap, ${refusals.count(Attention.MISSING_DOOR_CHECK)} value checks the door could make, " +
            "${refusals.count(RefusalKind.REFUSED_AT_END) - refusals.unexpected.size} other inputs refused at transaction end, ${refusals.count(RefusalKind.COULD_NOT_TELL)} could not tell, " +
            "${refusals.count(RefusalKind.NEVER_FIRES)} never fire, ${refusals.count(RefusalKind.SAFE)} safe, " +
            "${refusals.guaranteed.size} guaranteed constraints, ${refusals.duplicated.size} duplicated refusals, ${refusals.allowances.size} constraint allowances, " +
            "${refusals.secondRecords.size} second-record advisories, ${refusals.unrefusedPaths.size} unrefused-path advisories, " +
            "${refusals.count(GateAnswer.ERROR)} gate errors, ${refusals.count(GateAnswer.COULD_NOT_TELL)} gate could not tell, ${refusals.count(GateAnswer.SAFE)} gate safe, " +
            "${refusals.count(FillAnswer.ERROR) + refusals.count(FillAnswer.SCHEDULED_ERROR)} required-field errors, ${refusals.count(FillAnswer.REFUSED_AT_END)} required-field refused, ${refusals.count(FillAnswer.COULD_NOT_TELL)} required-field could not tell, ${refusals.count(FillAnswer.SAFE)} required-field safe, " +
            "${refusals.facts.proven.size} facts proven of ${refusals.facts.tried} tried (${refusals.facts.millis} ms), ${refusals.millis} ms" +
            if (refusals.witnessBounds == null) "" else ", ${refusals.witnessMillis} ms of witness search"

    /**
     * What the witness search says about a finding. A witness is the proof of an error and an addition to an input refused at the end. A finding that the witness rule
     * turned into "could not tell" shows what the search did, so that the author sees that the checker suspected an error and could not confirm it.
     */
    private fun StringBuilder.witnessOf(refusalFinding: RefusalFinding) {
        when (val witnessSearch = refusalFinding.witnessSearch) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine(
                    if (refusalFinding.kind == RefusalKind.REFUSED_AT_END) "  Reachable from empty books: a sequence of ${witnessSearch.length} ${if (witnessSearch.length == 1) "transaction" else "transactions"}, each run by the concrete run, ends with an input that the constraint refuses at the end (${witnessSearch.millis} ms):"
                    else "  Witness: a sequence of ${witnessSearch.length} ${if (witnessSearch.length == 1) "transaction" else "transactions"} from empty books, each run by the concrete run, reaches a state from which this firing ends forbidden (${witnessSearch.millis} ms):",
                )
                appendLine()
                appendLine("  ```")
                witnessSearch.proofLines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> if (refusalFinding.suspected != null) {
                appendLine()
                appendLine("  The witness search ran for ${witnessSearch.millis} ms and expanded ${witnessSearch.states} states. It stopped at ${witnessSearch.bound}.")
                if (witnessSearch.unknown.isNotEmpty()) {
                    appendLine("  ${witnessSearch.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    witnessSearch.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> if (refusalFinding.suspected != null) {
                appendLine()
                appendLine("  The witness search could not run: ${witnessSearch.reason}.")
            }
            null -> {}
        }
    }

    private fun StringBuilder.finding(refusalFinding: RefusalFinding) {
        appendLine("- **${refusalFinding.rule}**, through ${refusalFinding.write}, against ${refusalFinding.constraint}." + if (refusalFinding.suspected != null) " The tableau suspected ${if (refusalFinding.suspected == RefusalKind.SCHEDULED_ERROR) "a scheduled error" else "an error"}, and the witness search found no witness." else "")
        appendLine("  ${refusalFinding.reason}")
        if (refusalFinding.kind == RefusalKind.ERROR) witnessOf(refusalFinding)
        if (refusalFinding.inputCondition != null) {
            appendLine()
            appendLine(
                if (refusalFinding.attention == Attention.DOOR_GAP) "  The refused inputs are the inputs for which all of the following hold: the rule is set off, the input passes the refusals of the act that read the same values, and the state after the write is refused."
                else "  The refused inputs are the inputs for which all of the following hold: the rule is set off, and the state after the write is refused. No refusal of the act reads these values.",
            )
            appendLine()
            appendLine("  ```")
            refusalFinding.inputCondition.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (refusalFinding.ranges.isNotEmpty()) {
                appendLine()
                appendLine("  Among these inputs, the act fields take these values:")
                appendLine()
                refusalFinding.ranges.forEach { appendLine("  - $it") }
            }
        }
        if (refusalFinding.witness != null) {
            appendLine()
            appendLine(
                if (refusalFinding.kind == RefusalKind.REFUSED_AT_END) "  An example of such an input (the state before the write, with the act and the records that the rule reads):"
                else "  A state that the tableau found (the state before the write, with the act and the records that the rule reads):",
            )
            appendLine()
            appendLine("  ```")
            refusalFinding.witness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (refusalFinding.witnessCheck != null || refusalFinding.runCheck == null) {
                appendLine()
                appendLine("  ${checkLine(refusalFinding.witnessCheck, refused = true, printedCondition = refusalFinding.inputCondition != null)}")
            }
            if (refusalFinding.runCheck != null) {
                appendLine()
                appendLine("  ${runLine(refusalFinding.runCheck, broken = true)}")
            }
            if (refusalFinding.kind == RefusalKind.ERROR && refusalFinding.runReport != null) {
                appendLine()
                appendLine("  The concrete run of the whole transaction on this example:")
                appendLine()
                appendLine("  ```")
                refusalFinding.runReport.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
        }
        if (refusalFinding.complementWitness != null) {
            appendLine()
            appendLine("  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):")
            appendLine()
            appendLine("  ```")
            refusalFinding.complementWitness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
            if (refusalFinding.complementCheck != null || refusalFinding.complementRunCheck == null) {
                appendLine()
                appendLine("  ${checkLine(refusalFinding.complementCheck, refused = false, printedCondition = false)}")
            }
            if (refusalFinding.complementRunCheck != null) {
                appendLine()
                appendLine("  ${runLine(refusalFinding.complementRunCheck, broken = false)}")
            }
        }
        casesOf(refusalFinding.refusedCases)
        if (refusalFinding.kind != RefusalKind.ERROR) witnessOf(refusalFinding)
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
    private fun StringBuilder.casesOf(refusedCases: RefusedCases?, lead: CaseLead = CaseLead.REFUSED) {
        if (refusedCases == null || refusedCases.cases.isEmpty()) return
        appendLine()
        if (refusedCases.complete) appendLine("  ${lead.subject}, in the terms of the spec: ${lead.whole} exactly when one of these holds (`this` is the record that starts the rule, and the books meet every prohibition):")
        else appendLine("  ${lead.some}, in the terms of the spec, for example (the list may be incomplete${refusedCases.why?.let { ": $it" } ?: ""}; `this` is the record that starts the rule, and the books meet every prohibition):")
        appendLine()
        refusedCases.cases.take(CASES_SHOWN).forEach { appendLine("  - ${lead.line} $it") }
        if (refusedCases.cases.size > CASES_SHOWN) appendLine("  - and ${refusedCases.cases.size - CASES_SHOWN} more ${if (refusedCases.cases.size - CASES_SHOWN == 1) "case" else "cases"}")
        if (refusedCases.unconfirmed > 0) appendLine("  ${refusedCases.unconfirmed} further ${if (refusedCases.unconfirmed == 1) "case was" else "cases were"} left out, because the evaluator did not confirm ${if (refusedCases.unconfirmed == 1) "the case" else "them"}.")
    }

    /** A scheduled error: the reason, the path through the consequences, the example, and the concrete run of the whole transaction on the example. */
    private fun StringBuilder.scheduledFinding(refusalFinding: RefusalFinding) {
        appendLine("- **${refusalFinding.rule}**, through ${refusalFinding.write}, against ${refusalFinding.constraint}.")
        appendLine("  ${refusalFinding.reason}")
        if (refusalFinding.witness != null) {
            appendLine()
            appendLine("  An example of the books and of the record that the tick fires the rule for (record #0 is the record):")
            appendLine()
            appendLine("  ```")
            refusalFinding.witness.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
        }
        if (refusalFinding.runReport != null) {
            appendLine()
            appendLine("  The concrete run of the whole transaction on this example:")
            appendLine()
            appendLine("  ```")
            refusalFinding.runReport.lines().forEach { appendLine("  $it") }
            appendLine("  ```")
        }
        appendLine()
        appendLine("  ${runLine(refusalFinding.runCheck)}")
        witnessOf(refusalFinding)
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
    private fun StringBuilder.gateWitness(gateFinding: GateFinding) {
        when (val witnessSearch = gateFinding.search) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine("  Witness: a sequence of ${witnessSearch.length} ${if (witnessSearch.length == 1) "transaction" else "transactions"} from empty books, each run by the concrete run, reaches a state in which the rule fires on a member (${witnessSearch.millis} ms):")
                appendLine()
                appendLine("  ```")
                witnessSearch.steps.forEachIndexed { stepIndex, step -> appendLine("  ${stepIndex + 1}. ${step.text}") }
                appendLine("  ${witnessSearch.steps.size + 1}. ${witnessSearch.finalStep}")
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> {
                appendLine()
                appendLine("  The witness search ran for ${witnessSearch.millis} ms and expanded ${witnessSearch.states} states. It stopped at ${witnessSearch.bound}.")
                if (witnessSearch.unknown.isNotEmpty()) {
                    appendLine("  ${witnessSearch.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    witnessSearch.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> {
                appendLine()
                appendLine("  The witness search could not run: ${witnessSearch.reason}.")
            }
            null -> {}
        }
    }

    /** The section about writes that a refinement forbids: `undeletable` and `frozen`. A safe write is only counted. */
    private fun StringBuilder.gateSection(refusals: SpecRefusals) {
        appendLine()
        appendLine("## Writes that an undeletable or frozen refinement forbids")
        appendLine()
        val shown = refusals.gates.filter { it.answer != GateAnswer.SAFE }
        val safe = refusals.gates.size - shown.size
        appendLine(
            "A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) " +
                "of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: " +
                "one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. " +
                "Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. " +
                "When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.",
        )
        appendLine()
        if (refusals.gates.isEmpty()) { appendLine("This spec has no write that a gate could forbid."); return }
        appendLine("$safe of ${refusals.gates.size} ${if (refusals.gates.size == 1) "pair of a write and a gate is" else "pairs of a write and a gate are"} safe.")
        if (safe > 0) {
            appendLine()
            appendLine("| rule | write | refinement | gate | why safe |")
            appendLine("|---|---|---|---|---|")
            for (gateFinding in refusals.gates.filter { it.answer == GateAnswer.SAFE }) appendLine("| ${gateFinding.rule} | ${cell(gateFinding.write)} | ${gateFinding.refinement} | ${if (gateFinding.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} | ${cell(gateFinding.reason)} |")
        }
        for (gateFinding in shown) {
            appendLine()
            val what = if (gateFinding.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"
            appendLine("- **${gateFinding.rule}**, through ${gateFinding.write}, against the $what refinement ${gateFinding.refinement}: ${if (gateFinding.suspected) "could not tell (a suspected error)" else gateFinding.answer.word}.")
            appendLine("  ${gateFinding.reason}")
            if (gateFinding.example != null) {
                appendLine()
                appendLine("  A state that the tableau found (the state that the firing reads, with the rule's record):")
                appendLine()
                appendLine("  ```")
                gateFinding.example.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            casesOf(gateFinding.refusedCases, if (gateFinding.kind == GateKind.UNDELETABLE) CaseLead.DELETE else CaseLead.WRITE)
            gateWitness(gateFinding)
        }
    }


    /** The witness of a required-field finding. */
    private fun StringBuilder.fillWitness(fill: RequiredFieldFinding) {
        when (val witnessSearch = fill.search) {
            is WitnessResult.Found -> {
                appendLine()
                appendLine("  Reachable from empty books: a sequence of ${witnessSearch.length} ${if (witnessSearch.length == 1) "transaction" else "transactions"}, each run by the concrete run, ends with a firing that gives the required field an absent value (${witnessSearch.millis} ms):")
                appendLine()
                appendLine("  ```")
                witnessSearch.proofLines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            is WitnessResult.NoWitness -> if (fill.suspected != null) {
                appendLine()
                appendLine("  The witness search ran for ${witnessSearch.millis} ms and expanded ${witnessSearch.states} states. It stopped at ${witnessSearch.bound}.")
                if (witnessSearch.unknown.isNotEmpty()) {
                    appendLine("  ${witnessSearch.unknown.values.sum()} branches ended because a transaction could not be run. The most common reasons are:")
                    witnessSearch.unknown.entries.sortedByDescending { it.value }.take(3).forEach { appendLine("  - ${it.value} times: ${cell(it.key)}") }
                }
            }
            is WitnessResult.CannotSearch -> if (fill.suspected != null) {
                appendLine()
                appendLine("  The witness search could not run: ${witnessSearch.reason}.")
            }
            null -> {}
        }
    }

    /** The section about required fields that a selection may leave empty. A safe fill is only listed in a table. */
    private fun StringBuilder.fillSection(refusals: SpecRefusals) {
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
        if (refusals.fills.isEmpty()) { appendLine("This spec has no required field that a rule fills with a selection."); return }
        val safe = refusals.fills.filter { it.answer == FillAnswer.SAFE }
        appendLine("${safe.size} of ${refusals.fills.size} ${if (refusals.fills.size == 1) "fill is" else "fills are"} safe.")
        if (safe.isNotEmpty()) {
            appendLine()
            appendLine("| rule | field | how the rule fills the field | why safe |")
            appendLine("|---|---|---|---|")
            for (fill in safe) appendLine("| ${fill.rule} | ${cell(fill.field)} | ${cell(fill.text)} | ${cell(fill.reason)} |")
        }
        for (fill in refusals.fills.filter { it.answer != FillAnswer.SAFE }) {
            appendLine()
            appendLine("- **${fill.rule}**, field ${fill.field} (${fill.text}): ${if (fill.suspected != null) "could not tell (suspected: ${fill.suspected.word})" else fill.answer.word}.")
            appendLine("  ${fill.reason}")
            if (fill.example != null) {
                appendLine()
                appendLine("  A state that the tableau found (the state that the firing reads, with the rule's record):")
                appendLine()
                appendLine("  ```")
                fill.example.lines().forEach { appendLine("  $it") }
                appendLine("  ```")
            }
            casesOf(fill.refusedCases, CaseLead.EMPTY)
            fillWitness(fill)
        }
    }

    /** The sections about inputs that are refused when the transaction ends. The list of inputs that depend on the books appears only when [allInputs] is set. */
    private fun StringBuilder.refusedAtEnd(refusals: SpecRefusals, allInputs: Boolean) {
        val gaps = refusals.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention == Attention.DOOR_GAP }
        val missing = refusals.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention == Attention.MISSING_DOOR_CHECK }
        val rest = refusals.findings.filter { it.kind == RefusalKind.REFUSED_AT_END && it.attention != Attention.DOOR_GAP && it.attention != Attention.MISSING_DOOR_CHECK }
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

    fun markdown(refusals: SpecRefusals, allInputs: Boolean = false): String = buildString {
        appendLine("# Refusals: ${refusals.spec}")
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
        for (kind in RefusalKind.entries) {
            if (kind == RefusalKind.REFUSED_AT_END) {
                appendLine("| inputs refused at transaction end: door refusal with a gap | ${refusals.count(Attention.DOOR_GAP)} |")
                appendLine("| inputs refused at transaction end: value check that the door could make | ${refusals.count(Attention.MISSING_DOOR_CHECK)} |")
                appendLine("| inputs refused at transaction end: depend on the books | ${refusals.count(RefusalKind.REFUSED_AT_END) - refusals.unexpected.size} |")
            } else if (kind != RefusalKind.SCHEDULED_ERROR || refusals.count(kind) > 0) appendLine("| ${kind.word} | ${refusals.count(kind)} |")
        }
        appendLine("| writes against undeletable and frozen: error | ${refusals.count(GateAnswer.ERROR)} |")
        appendLine("| writes against undeletable and frozen: could not tell | ${refusals.count(GateAnswer.COULD_NOT_TELL)} |")
        appendLine("| writes against undeletable and frozen: safe | ${refusals.count(GateAnswer.SAFE)} |")
        appendLine("| required fields given an empty selection: error | ${refusals.count(FillAnswer.ERROR) + refusals.count(FillAnswer.SCHEDULED_ERROR)} |")
        appendLine("| required fields given an empty selection: the act can come back refused | ${refusals.count(FillAnswer.REFUSED_AT_END)} |")
        appendLine("| required fields given an empty selection: could not tell | ${refusals.count(FillAnswer.COULD_NOT_TELL)} |")
        appendLine("| required fields given an empty selection: safe | ${refusals.count(FillAnswer.SAFE)} |")
        appendLine()
        appendLine("The tableau took ${refusals.millis} ms." + if (refusals.witnessBounds == null) "" else " The witness searches added ${refusals.witnessMillis} ms (at most ${refusals.witnessBounds.maxSteps} steps and ${refusals.witnessBounds.millis / 1000} seconds for each search).")
        val suspected = refusals.findings.filter { it.suspected != null }
        if (refusals.witnessBounds != null) {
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
            if (kind == RefusalKind.COULD_NOT_TELL) refusedAtEnd(refusals, allInputs)
            appendLine()
            appendLine("## $title")
            appendLine()
            val list = refusals.findings.filter { it.kind == kind }
            if (list.isEmpty()) appendLine("None.") else {
                appendLine(intro)
                appendLine()
                list.forEach { if (kind == RefusalKind.SCHEDULED_ERROR) scheduledFinding(it) else finding(it) }
            }
        }
        gateSection(refusals)
        fillSection(refusals)
        appendLine()
        appendLine("## Safe")
        appendLine()
        val safe = refusals.findings.filter { it.kind == RefusalKind.SAFE }
        if (safe.isEmpty()) appendLine("None.") else {
            appendLine("For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.")
            appendLine()
            appendLine("| rule | constraint | write | state read |")
            appendLine("|---|---|---|---|")
            for (safeFinding in safe) appendLine("| ${safeFinding.rule} | ${cell(safeFinding.constraint)} | ${cell(safeFinding.write)} | ${safeFinding.readState} |")
        }
        appendLine()
        appendLine("## Bounds proven from the rules")
        appendLine()
        if (refusals.bounds.proven.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, " +
                    "although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, " +
                    "and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. " +
                    "The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. " +
                    "A bound that is proven late may rest on a bound that is proven earlier.",
            )
            for (bound in refusals.bounds.proven) {
                appendLine()
                appendLine("- **${bound.text}**" + if (bound.pass > 1) " (proven in pass ${bound.pass}, using the bounds proven before)" else "")
                bound.creators.forEach { appendLine("  - Creator: $it.") }
                bound.writers.forEach { appendLine("  - Writer: $it.") }
            }
        }
        val failed = refusals.bounds.unproven.filter { it.fromStartingValue }
        if (failed.isNotEmpty()) {
            appendLine()
            appendLine("Fields that start at a constant, where the bound at the constant was tried and not proven (${refusals.bounds.unproven.count { !it.bound.side.strict }} candidates in all were not proven):")
            appendLine()
            for (unprovenBound in failed) appendLine("- ${unprovenBound.bound.text}: ${unprovenBound.reason}.")
        }
        appendLine()
        appendLine("## Facts proven from the rules")
        appendLine()
        val facts = refusals.facts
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
            for (fact in facts.proven) {
                appendLine()
                appendLine("- **${fact.text}**" + if (fact.everyCommit) " (every commit keeps the fact)" else " (kept by every transaction; may be broken between commits)")
                fact.reasons.forEach { appendLine("  - $it") }
            }
            if (facts.unproven.isNotEmpty()) {
                appendLine()
                appendLine("Candidates that were tried and not proven:")
                appendLine()
                for (unprovenFact in facts.unproven) appendLine("- ${unprovenFact.invariant.text}: ${unprovenFact.reason}")
            }
        }
        appendLine()
        appendLine("## Advisory: constraints that the rules already guarantee")
        appendLine()
        if (refusals.guaranteed.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each constraint below holds in every settled state because of the rules alone. Every rule that creates a record of the constrained shape " +
                    "gives the new record values outside the forbidden configuration, and every other write that can move the constraint keeps the record " +
                    "outside the forbidden configuration. The proof never used the constraint itself as a fact about the state after a write. " +
                    "A redundant constraint is not an error. The constraint still keeps the promise if a later change to the rules breaks the guarantee, and the constraint tells a reader of the spec what the author intends. " +
                    "The proof may rest on a refusal at the door, as on every other prohibition that holds before the write, so a constraint and the refusal that the constraint rests on should not both be removed.",
            )
            for (guaranteed in refusals.guaranteed) {
                appendLine()
                appendLine("- **${guaranteed.constraint}**")
                appendLine("  Records are created by ${guaranteed.creators.joinToString(", ")}.")
                guaranteed.steps.forEach { appendLine("  - $it") }
            }
        }
        appendLine()
        appendLine("## Advisory: refusals that duplicate a constraint")
        appendLine()
        if (refusals.duplicated.isEmpty()) appendLine("None.") else {
            appendLine(
                "Each refusal below turns away only acts that would end in a refused state anyway. For each act that breaks the refusal, the named rule runs when " +
                    "the act arrives, the rule writes a state that the named constraint refuses, and no rule repairs the state, so the transaction would roll back. " +
                    "Keeping the refusal can still be good style, because a refusal at the door gives a clean answer instead of a rollback. " +
                    "The refusal may be the very guard that a guaranteed constraint above rests on, so the refusal and that constraint should not both be removed.",
            )
            for (duplicated in refusals.duplicated) {
                appendLine()
                appendLine("- **${duplicated.refusal}** over the act ${duplicated.act}: the rule ${duplicated.rule}, through ${duplicated.write}, breaks the constraint ${duplicated.constraint}.")
            }
        }
        appendLine()
        appendLine("## Advisory: what a constraint allows")
        appendLine()
        if (refusals.allowances.isEmpty()) appendLine("None.") else {
            appendLine(
                "For each shape or refinement that a prohibition names, the tableau asked, in the state between transactions with every prohibition of the spec assumed, whether any record of the shape can exist, " +
                    "and whether two different records of the shape can exist at the same time. When the answer is no, the constraint that causes the answer is named, found by asking again with that constraint alone, " +
                    "or the smallest combination of constraints when no single constraint causes the answer. The report stays quiet when the limit is written in plain words, as in `never (S where count(S) > 1)`. " +
                    "A limit that the spelling of a constraint hides can be a slip, for example a comparison that should have been an equality, so the author may want to check that the limit is the one that the spec means. " +
                    "This is not an error, and no finding above depends on it.",
            )
            for (allowance in refusals.allowances) {
                appendLine()
                appendLine("- **${allowance.sentence}**")
                allowance.constraints.forEach { appendLine("  - $it") }
            }
        }
        appendLine()
        appendLine("## Advisory: a rule that can create a second record for the same member")
        appendLine()
        if (refusals.secondRecords.isEmpty()) appendLine("None.") else {
            appendLine(
                "A rule that reacts to a record entering a shape, and creates a record that links back to the member with `this`, runs again when the member leaves the shape and enters the shape again. " +
                    "Each advisory below rests on a witness: a sequence of transactions from empty books, run by the independent evaluator, in which the rule fires for a member that already has such a record and creates another. " +
                    "The advisory is not an error. Some specs want one record for each time that the member enters the shape.",
            )
            for (secondRecord in refusals.secondRecords) {
                appendLine()
                appendLine("- **Advisory: ${secondRecord.sentence}**")
                secondRecord.witness.proofLines().forEach { appendLine("  - $it") }
                appendLine("  ${secondRecord.suggestion}")
            }
        }
        appendLine()
        appendLine("## Advisory: a refusal on one act that another path to the same state lacks")
        appendLine()
        if (refusals.unrefusedPaths.isEmpty()) appendLine("None.") else {
            appendLine(
                "A refusal on an act keeps a state out of the books only for the changes that the act makes. When a rule of the act copies a field of the act into a record, and another act can lead to a record in the same state, " +
                    "the refusal does not cover that other path. Each advisory below rests on a witness: a sequence of transactions from empty books, run by the independent evaluator, " +
                    "that ends with a record in the state that the refusal turns away, in a transaction that the refused act did not start. The advisory is not an error. The other path may be meant.",
            )
            for (unrefusedPath in refusals.unrefusedPaths) {
                appendLine()
                appendLine("- **Advisory: ${unrefusedPath.sentence}**")
                unrefusedPath.witness.proofLines().forEach { appendLine("  - $it") }
                appendLine("  ${unrefusedPath.suggestion}")
            }
        }
        appendLine()
        appendLine("## Advisories that the tableau could not decide")
        appendLine()
        if (refusals.notes.isEmpty()) appendLine("None.") else {
            appendLine("No advisory is reported for the cases below, because the tableau could not tell.")
            appendLine()
            for (note in refusals.notes) appendLine("- ${note.subject}: ${note.why}")
        }
        appendLine()
        appendLine("## Constraints that the tableau cannot read")
        appendLine()
        if (refusals.unreadable.isEmpty()) appendLine("None.") else {
            appendLine("No question was asked about these constraints.")
            appendLine()
            for (unreadable in refusals.unreadable) appendLine("- ${unreadable.index}: ${unreadable.written}. Left out because ${unreadable.reason}.")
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
        for (refusals in results) {
            appendLine("| [${refusals.spec}](refusals-${refusals.spec}$suffix.md) | ${refusals.count(RefusalKind.ERROR)} | ${refusals.count(RefusalKind.SCHEDULED_ERROR)} | ${refusals.count(Attention.DOOR_GAP)} | ${refusals.count(Attention.MISSING_DOOR_CHECK)} | ${refusals.count(RefusalKind.REFUSED_AT_END) - refusals.unexpected.size} | ${refusals.count(RefusalKind.COULD_NOT_TELL)} | ${refusals.count(RefusalKind.NEVER_FIRES)} | ${refusals.count(RefusalKind.SAFE)} | ${refusals.guaranteed.size} | ${refusals.duplicated.size} | ${refusals.allowances.size} | ${refusals.secondRecords.size} | ${refusals.unrefusedPaths.size} | ${refusals.count(GateAnswer.ERROR)} | ${refusals.count(GateAnswer.COULD_NOT_TELL)} | ${refusals.count(FillAnswer.ERROR) + refusals.count(FillAnswer.SCHEDULED_ERROR)} | ${refusals.count(FillAnswer.REFUSED_AT_END)} | ${refusals.count(FillAnswer.COULD_NOT_TELL)} | ${refusals.millis} | ${refusals.witnessMillis} |")
        }
        fun total(kind: RefusalKind) = results.sumOf { it.count(kind) }
        appendLine("| total | ${total(RefusalKind.ERROR)} | ${total(RefusalKind.SCHEDULED_ERROR)} | ${results.sumOf { it.count(Attention.DOOR_GAP) }} | ${results.sumOf { it.count(Attention.MISSING_DOOR_CHECK) }} | ${total(RefusalKind.REFUSED_AT_END) - results.sumOf { it.unexpected.size }} | ${total(RefusalKind.COULD_NOT_TELL)} | ${total(RefusalKind.NEVER_FIRES)} | ${total(RefusalKind.SAFE)} | ${results.sumOf { it.guaranteed.size }} | ${results.sumOf { it.duplicated.size }} | ${results.sumOf { it.allowances.size }} | ${results.sumOf { it.secondRecords.size }} | ${results.sumOf { it.unrefusedPaths.size }} | ${results.sumOf { refusals -> refusals.count(GateAnswer.ERROR) }} | ${results.sumOf { refusals -> refusals.count(GateAnswer.COULD_NOT_TELL) }} | ${results.sumOf { refusals -> refusals.count(FillAnswer.ERROR) + refusals.count(FillAnswer.SCHEDULED_ERROR) }} | ${results.sumOf { refusals -> refusals.count(FillAnswer.REFUSED_AT_END) }} | ${results.sumOf { refusals -> refusals.count(FillAnswer.COULD_NOT_TELL) }} | ${results.sumOf { it.millis }} | ${results.sumOf { it.witnessMillis }} |")
        val errors = results.flatMap { refusals -> refusals.findings.filter { it.kind == RefusalKind.ERROR }.map { refusals.spec to it } }
        appendLine()
        appendLine("## Every error (every firing is refused)")
        appendLine()
        if (errors.isEmpty()) appendLine("None.")
        for ((spec, finding) in errors) appendLine("- $spec: the rule ${finding.rule} against ${finding.constraint}.")
        val scheduled = results.flatMap { refusals -> refusals.findings.filter { it.kind == RefusalKind.SCHEDULED_ERROR }.map { refusals.spec to it } }
        val gateErrors = results.flatMap { refusals -> refusals.gates.filter { it.answer == GateAnswer.ERROR }.map { refusals.spec to it } }
        appendLine()
        appendLine("## Every write that an undeletable or frozen refinement forbids (one firing meets a member, with a witness)")
        appendLine()
        if (gateErrors.isEmpty()) appendLine("None.")
        for ((spec, finding) in gateErrors) appendLine("- $spec: the rule ${finding.rule}, through ${finding.write}, against ${if (finding.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} ${finding.refinement}.")
        val gateSuspected = results.flatMap { refusals -> refusals.gates.filter { it.answer == GateAnswer.COULD_NOT_TELL }.map { refusals.spec to it } }
        appendLine()
        appendLine("## Every write against undeletable or frozen that could not be told (suspected, no witness)")
        appendLine()
        if (gateSuspected.isEmpty()) appendLine("None.")
        for ((spec, finding) in gateSuspected) appendLine("- $spec: the rule ${finding.rule}, through ${finding.write}, against ${if (finding.kind == GateKind.UNDELETABLE) "undeletable" else "frozen"} ${finding.refinement}.")
        val fillAnswers = results.flatMap { refusals -> refusals.fills.filter { it.answer != FillAnswer.SAFE }.map { refusals.spec to it } }
        appendLine()
        appendLine("## Every required field that a selection may leave empty (not safe)")
        appendLine()
        if (fillAnswers.isEmpty()) appendLine("None.")
        for ((spec, finding) in fillAnswers) appendLine("- $spec: the rule ${finding.rule}, field ${finding.field}: ${if (finding.suspected != null) "could not tell (suspected: ${finding.suspected.word})" else finding.answer.word}.")
        appendLine()
        appendLine("## Every scheduled error (one firing can end in a forbidden state)")
        appendLine()
        if (scheduled.isEmpty()) appendLine("None.")
        for ((spec, finding) in scheduled) {
            val run = when (finding.runCheck?.status) {
                CheckOutcome.Status.AGREED -> "confirmed by the concrete run"
                CheckOutcome.Status.DISAGREED -> "the concrete run disagrees"
                CheckOutcome.Status.UNCHECKED -> "not confirmed by the concrete run"
                null -> "no concrete run"
            }
            appendLine("- $spec: the rule ${finding.rule} against ${finding.constraint} ($run).")
        }
        appendLine()
        appendLine("## Every input that the door check leaves to the end of the transaction")
        appendLine()
        val unexpected = results.flatMap { refusals -> refusals.unexpected.map { refusals.spec to it } }
        if (unexpected.isEmpty()) appendLine("None.")
        for ((spec, finding) in unexpected) {
            val range = if (finding.ranges.isEmpty()) "" else " (${finding.ranges.joinToString("; ")})"
            appendLine("- $spec, ${if (finding.attention == Attention.DOOR_GAP) "a refusal with a gap" else "a value check that the door could make"}: the rule ${finding.rule} against ${finding.constraint}$range.")
        }
        appendLine()
        appendLine("## Every advisory")
        appendLine()
        val advisories = results.flatMap { refusals ->
            refusals.guaranteed.map { "- ${refusals.spec}: the rules already guarantee ${it.constraint}." } +
                refusals.duplicated.map { "- ${refusals.spec}: the refusal ${it.refusal} duplicates the constraint ${it.constraint}, through the rule ${it.rule}." } +
                refusals.allowances.map { "- ${refusals.spec}: ${it.sentence}" } +
                refusals.secondRecords.map { "- ${refusals.spec}: ${it.sentence}" } +
                refusals.unrefusedPaths.map { "- ${refusals.spec}: ${it.sentence}" }
        }
        if (advisories.isEmpty()) appendLine("None.") else advisories.forEach { appendLine(it) }
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}
