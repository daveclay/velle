package velle.validation

import velle.proof.WitnessSearchLength
import velle.translation.Example

// What a check says of the prover's search for a sequence of requests from an empty system that leads to a problem
// (`velle.proof.GateVerdict`, `velle.proof.ConstraintVerdict`).

/** "these steps from an empty system lead to [toWhat]: (1) ...; (2) ...". */
internal fun stepsLeadInWords(steps: List<String>, toWhat: String): String {
    val numbered = steps.mapIndexed { index, step -> "(${index + 1}) $step" }.joinToString("; ")
    return "these steps from an empty system lead to $toWhat: $numbered"
}

/**
 * The sentences of a notice when the prover finds records for which [whatHappens], [state] when the records can be
 * shown, but no sequence of requests it tried within [limit] leads to them.
 */
internal fun notReachedInWords(state: Example?, limit: WitnessSearchLength, whatHappens: String): String {
    val records = state?.let { found -> " The records were ${found.describedInWords("")}." } ?: ""
    val longer = if (limit == WitnessSearchLength.SHORT) " `velle validate --search-longer` tries longer sequences." else ""
    return "The compiler found records for which $whatHappens, but no sequence of requests and ticks of up to " +
        "${limit.inWords} from an empty system that it tried leads to them, so the spec compiles.$records$longer"
}
