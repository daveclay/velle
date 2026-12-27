package velle

import velle.proof.ConditionEngines
import velle.proof.WitnessSearchLength
import velle.solver.SolverUnavailable
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess

/**
 * The `velle` command: `validate`, `compare`, and `describe`, each printing Markdown for an
 * assistant to read and a product owner to be shown. It writes no file, and calls neither git
 * nor the network. Each reads its files, then works on their text, which the authoring MCP
 * server hands it directly. `try` runs a system, so it lives in the API layer (`apis/json`),
 * whose entry point `velle.api.VelleCommandKt` runs this command for the rest;
 * `skills/velle-design/scripts/velle` runs that entry point from the skill's jar.
 */
fun main(arguments: Array<String>) {
    exitWith(Cli.run(arguments.toList()))
}

/** Prints what a run of the command says, in UTF-8 whatever the machine's locale, and exits with its code. */
fun exitWith(outcome: CommandOutcome) {
    val standardOutput = PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8)
    standardOutput.print(outcome.text)
    standardOutput.flush()
    exitProcess(outcome.exitCode)
}

/** What one run of the command prints, and the code it exits with. */
data class CommandOutcome(val text: String, val exitCode: Int) {
    companion object {
        /** The command did what was asked. */
        const val DONE = 0

        /** A draft does not validate, a file is missing, or a name is not in the spec. */
        const val REFUSED = 1

        /** The command was not given a subcommand it knows, or not the right number of files. */
        const val USAGE = 2

        /**
         * This machine cannot run the compiler: here, the solver it proves a spec with cannot start. The launcher
         * `skills/velle-design/scripts/velle` exits with the same code when it finds no Java or no jar.
         */
        const val MACHINE_CANNOT_RUN = 3

        fun done(text: String) = CommandOutcome(text, DONE)
        fun refused(text: String) = CommandOutcome(text, REFUSED)
    }
}

object Cli {

    val usage = listOf(
        "Usage:",
        "",
        "    velle validate <draft.velle> [--search-longer]",
        "    velle compare <before.velle> <after.velle>",
        "    velle describe <draft.velle> [<Name>]",
        "    velle try <draft.velle> <scenario.json>",
        "",
        "`validate` says whether the draft validates, and if not, why. With `--search-longer` it tries longer sequences of",
        "requests when it looks for one that leads to a problem.",
        "`compare` says what changed from one version of a spec to another. Both must validate.",
        "`describe` says what the draft says, or with a Name, what it says about that shape, act, refinement, or rule.",
        "`try` runs a scenario's steps on the draft, from an empty system, and says what each step did.",
        "",
        "Each prints Markdown and changes no file.",
        "",
    ).joinToString("\n")

    fun run(arguments: List<String>): CommandOutcome = unlessTheMachineCannotRun { outcomeOf(arguments) }

    /**
     * [work]'s outcome, or, when the solver cannot start on this machine, its message with the exit code for a machine
     * that cannot run the compiler. That is never reported as a problem in the author's spec.
     */
    fun unlessTheMachineCannotRun(work: () -> CommandOutcome): CommandOutcome = try {
        work()
    } catch (unavailable: SolverUnavailable) {
        CommandOutcome(unavailable.message + "\n", CommandOutcome.MACHINE_CANNOT_RUN)
    }

    private fun outcomeOf(arguments: List<String>): CommandOutcome {
        val subcommand = arguments.firstOrNull() ?: return usageOutcome()
        val operands = arguments.drop(1)
        return when (subcommand) {
            "validate" -> validateCommand(operands)
            "compare" -> if (operands.size == 2) compare(operands[0], operands[1]) else usageOutcome()
            "describe" -> if (operands.size in 1..2) describe(operands[0], operands.getOrNull(1)) else usageOutcome()
            else -> usageOutcome()
        }
    }

    private fun usageOutcome() = CommandOutcome(usage, CommandOutcome.USAGE)

    /** `validate <draft>`, or `validate --search-longer <draft>`, which searches longer for a sequence of requests that leads to a problem. */
    private fun validateCommand(operands: List<String>): CommandOutcome {
        val searchLonger = SEARCH_LONGER in operands
        val paths = operands.filter { operand -> operand != SEARCH_LONGER }
        if (paths.size != 1) return usageOutcome()
        val length = if (searchLonger) WitnessSearchLength.LONG else WitnessSearchLength.SHORT
        return ConditionEngines.searching(length) { validate(paths.single()) }
    }

    private const val SEARCH_LONGER = "--search-longer"

    fun validate(path: String): CommandOutcome = validated(path, Draft.read(path))

    /** [validate] for a spec given as text, called [name] in the answer. */
    fun validateText(name: String, source: String): CommandOutcome = unlessTheMachineCannotRun { validated(name, Draft.of(name, source)) }

    private fun validated(name: String, draft: Draft): CommandOutcome = when (draft) {
        is Draft.Valid -> CommandOutcome.done("`$name` validates.\n" + advisories(draft.version) + notices(draft.version))
        is Draft.Refused -> CommandOutcome.refused(draft.report)
    }

    /** What the compiler could not settle about a draft that validates. */
    private fun notices(version: SpecVersion): String {
        val notices = Validator.notices(version.source)
        if (notices.isEmpty()) return ""
        return buildString {
            appendLine()
            appendLine("## What the compiler could not settle")
            appendLine()
            appendLine("Each is something the compiler did not prove either way. None stops it validating.")
            appendLine()
            notices.forEach { notice -> appendLine(notice.asListItem()) }
        }
    }

    /** What the compiler advises about a draft that validates: what the author may not have meant. */
    private fun advisories(version: SpecVersion): String {
        val advisories = Validator.advisories(version.source)
        if (advisories.isEmpty()) return ""
        return buildString {
            appendLine()
            appendLine("## What the compiler advises")
            appendLine()
            appendLine("Each is something the spec says that its author may not have meant. None stops it validating.")
            appendLine()
            advisories.forEach { advisory -> appendLine(advisory.asListItem()) }
        }
    }

    fun compare(beforePath: String, afterPath: String): CommandOutcome = compared(Draft.read(beforePath), Draft.read(afterPath))

    /** [compare] for two specs given as text, called [beforeName] and [afterName] in the answer. */
    fun compareText(beforeName: String, beforeSource: String, afterName: String, afterSource: String): CommandOutcome =
        unlessTheMachineCannotRun { compared(Draft.of(beforeName, beforeSource), Draft.of(afterName, afterSource)) }

    private fun compared(before: Draft, after: Draft): CommandOutcome {
        if (before is Draft.Valid && after is Draft.Valid) {
            return CommandOutcome.done(SpecComparison.report(before.version, after.version))
        }
        val reports = listOf(before, after).filterIsInstance<Draft.Refused>().map { refused -> refused.report }
        return CommandOutcome.refused(reports.joinToString("\n"))
    }

    fun describe(path: String, name: String?): CommandOutcome = described(path, Draft.read(path), name)

    /** [describe] for a spec given as text, called [fileName] in the answer. */
    fun describeText(fileName: String, source: String, name: String?): CommandOutcome =
        unlessTheMachineCannotRun { described(fileName, Draft.of(fileName, source), name) }

    private fun described(path: String, draft: Draft, name: String?): CommandOutcome {
        val version = when (draft) {
            is Draft.Valid -> draft.version
            is Draft.Refused -> return CommandOutcome.refused(draft.report)
        }
        if (name == null) return CommandOutcome.done(DescriptionReport.rendered(SpecDescription.of(version)))
        val focusNames = SpecDescription.focusNames(version)
        if (name in focusNames) return CommandOutcome.done(DescriptionReport.rendered(SpecDescription.of(version, name)))
        val ruleNames = SpecDescription.ruleNames(version)
        if (name in ruleNames) return CommandOutcome.done(DescriptionReport.rendered(SpecDescription.ofRule(version, name, ruleOpening(path, name, version))))
        val base = focusNames.entries.firstOrNull { baseAndRefinements -> name in baseAndRefinements.value }?.key
            ?: return CommandOutcome.refused(unknownName(path, name, focusNames, ruleNames))
        val opening = "$name is a refinement of $base, so this describes $base and everything about it."
        return CommandOutcome.done(DescriptionReport.rendered(SpecDescription.of(version, base, opening)))
    }

    /** "SendReceipt is a rule over PaidInvoice, a refinement of Invoice. `velle describe billing.velle Invoice` says everything about Invoice." */
    private fun ruleOpening(path: String, ruleName: String, version: SpecVersion): String {
        val rule = version.declarations.map { located -> located.decl }.filterIsInstance<RuleDecl>().first { declaration -> declaration.name == ruleName }
        val over = Sentences.leftmostName(rule.condition)
        val base = version.baseOf(over)
        val overWords = if (over == base) over else "$over, a refinement of $base"
        return "$ruleName is a rule over $overWords. `velle describe $path $base` says everything about $base."
    }

    /** A message as one item of a Markdown list, its later lines kept inside the item. */
    private fun unknownName(path: String, name: String, focusNames: Map<String, List<String>>, ruleNames: List<String>): String = buildString {
        appendLine("`$name` is not the name of a shape, an act, a refinement, or a rule in `$path`. The names it could be,")
        appendLine("each shape or act with its refinements under it:")
        appendLine()
        focusNames.forEach { (base, refinements) ->
            appendLine("- $base")
            refinements.forEach { refinement -> appendLine("  - $refinement") }
        }
        if (ruleNames.isEmpty()) return@buildString
        appendLine()
        appendLine("and the rules:")
        appendLine()
        ruleNames.forEach { ruleName -> appendLine("- $ruleName") }
    }
}
