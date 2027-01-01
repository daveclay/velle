package velle

/** One change [rule] asked for when it fired for the record [askedFor]. */
internal class AskedByARule(val rule: RuleDecl, val askedFor: Long, val change: Mutation)

/**
 * What the rules fired by one act and its parts have asked of each record so far (Reference §6). The act and its
 * parts arrive in one commit and have no order, so two of them may not ask for different things of one record:
 * the act is refused. Two that ask for the same thing agree, and the thing is done once. Two rules that fire for
 * one and the same record are the compiler's to keep apart (checks.md V1 and V23).
 */
internal class ChangesAsked(private val system: VelleSystem, private val transaction: Transaction) {
    private val askedByRecord = HashMap<Long, MutableList<AskedByARule>>()

    /** The records a firing has deleted. */
    val deleted: Set<Long> get() = deletedRecords
    private val deletedRecords = mutableSetOf<Long>()

    /** [changes], which [rule] asks for in firing for [askedFor], without those another firing has already made; refuses the act when one opposes another. */
    fun withoutRepeats(rule: RuleDecl, askedFor: Long, changes: List<Mutation>): List<Mutation> {
        val newChanges = changes.filter { change -> !alreadyMade(AskedByARule(rule, askedFor, change)) }
        changes.forEach { change -> remember(AskedByARule(rule, askedFor, change)) }
        return newChanges
    }

    private fun alreadyMade(asked: AskedByARule): Boolean {
        val record = recordChanged(asked.change) ?: return false
        val byOthers = askedByRecord[record].orEmpty().filter { earlier -> earlier.askedFor != asked.askedFor }
        byOthers.firstOrNull { earlier -> opposes(earlier.change, asked.change) }?.let { earlier ->
            throw NeverViolation(RejectionBuilder(system, transaction, emptyList()).buildForOpposingChanges(record, earlier, asked))
        }
        return byOthers.any { earlier -> isTheSameChange(earlier.change, asked.change) }
    }

    private fun remember(asked: AskedByARule) {
        val record = recordChanged(asked.change) ?: return
        askedByRecord.getOrPut(record) { mutableListOf() }.add(asked)
        if (asked.change is Mutation.Delete) deletedRecords.add(record)
    }

    private fun recordChanged(change: Mutation): Long? = when (change) {
        is Mutation.Create -> null
        is Mutation.Assign -> change.id
        is Mutation.Delete -> change.id
    }

    /** Whether two changes of one record cannot both be done in every order with one result. */
    private fun opposes(first: Mutation, second: Mutation): Boolean {
        if (first is Mutation.Delete || second is Mutation.Delete) return !(first is Mutation.Delete && second is Mutation.Delete)
        if (first !is Mutation.Assign || second !is Mutation.Assign || first.field != second.field) return false
        return !isTheSameChange(first, second) && !stepTogether(first.step, second.step)
    }

    private fun stepTogether(first: FieldStep, second: FieldStep): Boolean =
        first is FieldStep.Steps && second is FieldStep.Steps && first.kind == second.kind

    /** Whether doing [second] after [first] does nothing more: two deletes, or one field set twice to one value. */
    private fun isTheSameChange(first: Mutation, second: Mutation): Boolean = when {
        first is Mutation.Delete && second is Mutation.Delete -> true
        first !is Mutation.Assign || second !is Mutation.Assign || first.field != second.field -> false
        first.step != FieldStep.Sets || second.step != FieldStep.Sets -> false
        else -> system.evaluator.valueEquals(first.value, second.value)
    }
}
