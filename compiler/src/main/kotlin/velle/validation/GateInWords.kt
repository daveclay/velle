package velle.validation

import velle.proof.GateVerdict
import velle.proof.WitnessSearchLength

// What V5 and V27 say of the prover's answer to a gate question (`velle.proof.GateQuestion`).

/** The clause after "and" when a sequence of requests reaches a firing that [doesWhat]: "these requests lead to a firing that ...: 1. ...". */
internal fun gateReachedInWords(reached: GateVerdict.Reached, doesWhat: String): String {
    val steps = reached.steps.mapIndexed { index, step -> "(${index + 1}) $step" }.joinToString("; ")
    return "these steps from an empty system lead to a firing that $doesWhat: $steps"
}

/** The sentences of a notice when the prover finds a firing that [doesWhat] in books that no sequence of requests it tried reaches. */
internal fun gateNotReachedInWords(notReached: GateVerdict.NotReached, doesWhat: String): String {
    val books = notReached.state?.let { state -> " The records were ${state.describedInWords("")}." } ?: ""
    val longer = if (notReached.limit == WitnessSearchLength.SHORT) " `velle validate --search-longer` tries longer sequences." else ""
    return "The compiler found records for which the rule $doesWhat, but no sequence of requests and ticks of up to " +
        "${notReached.limit.inWords} from an empty system that it tried leads to them, so the spec compiles.$books$longer"
}
