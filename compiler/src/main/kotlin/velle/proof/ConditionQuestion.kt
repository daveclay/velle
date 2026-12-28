package velle.proof

import velle.Expr
import velle.Model
import velle.Printer
import velle.RefExpr

/** One condition of a question about a record: a rule's or a refinement's condition, or a predicate read on the record. */
sealed interface Condition {
    val printed: String

    /** The record meets [condition], as a rule's `when` or a refinement's `=` reads it. */
    data class Membership(val condition: RefExpr) : Condition {
        override val printed: String get() = Printer.refExpr(condition)
    }

    /** [expression] holds when read on the record in [scope]. */
    data class Predicate(val expression: Expr, val scope: String) : Condition {
        override val printed: String get() = Printer.expr(expression)
    }
}

/** The answer to whether some conditions can all hold for one record. */
sealed interface ConditionAnswer {
    /** The prover answered "never": no record meets them all. */
    data object Proven : ConditionAnswer

    /** A record meets them all, and the evaluator confirms it: every value in [example] is a real field value. */
    data class ShownWrong(val example: Example) : ConditionAnswer

    /** Neither could be shown, for [reason]. */
    data class NotProven(val reason: NotProvenReason) : ConditionAnswer
}

sealed interface NotProvenReason {
    /** The question was not settled within the work the compiler allows itself. */
    data object SolverCouldNotTell : NotProvenReason

    /** The prover's example has a value no field can hold, such as a decimal with no end, or a value of an extension type. */
    data class ExampleNotBuilt(val why: String) : NotProvenReason

    /**
     * The prover's example runs through no unknown, and the evaluator disagrees with it: a fault in Velle, not in the
     * spec. Velle cannot trust its own verdict, so the spec does not compile, with [message].
     */
    data class FaultInVelle(val message: String) : NotProvenReason

    /** The question is not one the compiler asks of this rule, for the reason [why], a clause that follows "because". */
    data class NotAsked(val why: String) : NotProvenReason

    /** The condition solver settled the question neither way, for the reason [why], a clause that follows "because". */
    data class ConditionSolverCouldNotTell(val why: String) : NotProvenReason
}

/**
 * The message of a fault in Velle (`wiki/Normative/checks.md` V9): the prover's example
 * runs through no unknown and the evaluator disagrees with it. It names the condition and asks for a report, and never
 * says the author's spec is wrong.
 */
object FaultInVelleMessage {
    fun of(base: String, condition: Condition, example: Example): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that it meets `${condition.printed}`; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."

    /** The fault for a rule's body: the prover found a record that still meets the rule's condition after the body runs, and the runtime says it does not. */
    fun ofBody(base: String, rule: velle.RuleDecl, example: Example): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that it still meets the condition of rule '${rule.name}' after the rule's body runs; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."
}
