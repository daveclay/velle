package velle.validation

import velle.*

// ── V16: quiescence (condition-graph cycles broken by disarms) ───────────

internal fun Validator.checkQuiescence() {
    val commitRules = model.rules.values.filter { rule -> firesOnCommit(rule) || rule.preposition == "after" }
    val rulesFiredBy = commitRules.associateWith { rule -> rulesFiredByCommitsOf(rule, commitRules) }
    for (cascade in cyclesIn(rulesFiredBy)) checkCascade(cascade)
}

/**
 * V16 for one [cascade]: an error when every rule of it is shown not to make its own condition false, and a notice
 * when no rule is proven to and the compiler could not tell for some of them.
 */
private fun Validator.checkCascade(cascade: List<RuleDecl>) {
    val answers = cascade.map { rule -> guardAnswer(rule) }
    if (GuardAnswer.GUARDED in answers) return
    val untold = cascade.filter { rule -> guardAnswer(rule) == GuardAnswer.COULD_NOT_TELL }
    if (untold.isEmpty()) {
        diagnostics.add(Diagnostic("V16", cascadeMessage(cascade)))
        return
    }
    val firstUntold = untold.first()
    val cycle = if (cascade.size == 1) "rule '${firstUntold.name}' fires from what it creates itself, round and round"
        else "rules ${cascade.joinToString(", ") { rule -> "'${rule.name}'" }} each fire from what the one before creates, round and round"
    diagnostics.add(Diagnostic.notice("V16", "$cycle, and the compiler could not tell whether '${firstUntold.name}' makes its own " +
        "condition false, because ${whyGuardUntold(firstUntold)}. If no rule of the cycle does, the rules fire without end (Reference §18)"))
}

/** The [commitRules] a commit that [rule] produces can make fire. */
internal fun Validator.rulesFiredByCommitsOf(rule: RuleDecl, commitRules: List<RuleDecl>): List<RuleDecl> {
    val produced = possibleCommits.filter { commit -> commit.byRule === rule }
    return commitRules.filter { fired -> produced.any { commit -> affects(commit, fired) } }
}

/** V16: rules that each fire from what the one before creates, with no guard among them. */
private fun Validator.cascadeMessage(rules: List<RuleDecl>): String {
    val names = rules.map { rule -> "'${rule.name}'" }
    val fix = "so it fires once per record (Reference §18)"
    return when (rules.size) {
        1 -> "rule ${names.single()} fires from what it creates itself, round and round, and never makes " +
            "its own condition false; guard it $fix"
        2 -> "rules ${names[0]} and ${names[1]} each fire from what the other creates, round and round, " +
            "and neither makes its own condition false; guard one of them $fix"
        else -> "rules ${names.dropLast(1).joinToString(", ")}, and ${names.last()} each fire from what the " +
            "one before creates, round and round, and none makes its own condition false; guard one of them $fix"
    }
}
