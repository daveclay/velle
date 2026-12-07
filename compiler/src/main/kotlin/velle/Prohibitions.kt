package velle

/**
 * `never` enforcement [S5]. A constraint binds every transaction's *final* state
 * (Reference §21), and state changes only through commits — so a prohibition reading
 * nothing an envelope wrote (and not reading the clock, which moves between envelopes)
 * held at the last transaction end and still holds. The relevance test is
 * [ConditionWatcher.canChangeUnder] over the footprint, plus time reads. A refusal binds
 * its request when the request arrives, at the door.
 */
internal class Prohibitions(private val system: VelleSystem) {
    private val model get() = system.model

    /** The door set (Reference §21): the prohibitions evaluated once at the act's own
     *  commit and skipped at the transaction end. They are the refusals and the
     *  constraints whose verdict no rule can change. Computed
     *  by the validator (`validation/DoorSet.kt`). */
    private val doorNevers: Set<Int> by lazy { Validator(model).doorNevers }

    /**
     * The act's door: only the door set, only over the act's own commit ([footprint]),
     * no time bypass (time never makes a commit relevant).
     */
    fun checkAtDoor(transaction: Transaction, footprint: Footprint) {
        for ((index, never) in model.nevers.withIndex()) {
            val watcher = system.watchers.neverWatchers[index] ?: continue
            if (index !in doorNevers || !watcher.canChangeUnder(footprint)) continue
            refuseIfViolated(index, never, watcher, transaction)
        }
    }

    /**
     * The transaction's end, over the envelope's cumulative footprint. At the end of an
     * act's transaction the door set is skipped — a refusal in it was answered at the door,
     * whatever the rules changed since, and no rule can have moved a constraint in it —
     * except a clock-reading constraint, which V30 refuses and the backstop still catches
     * here when an unvalidated spec runs.
     */
    fun checkAtClose(transaction: Transaction) {
        for ((index, never) in model.nevers.withIndex()) {
            val watcher = system.watchers.neverWatchers[index] ?: continue
            val readsTime = watcher.summary.readsTime
            val isRefusal = watcher.bases.all { base -> base in model.transients }
            if (transaction.act != null && index in doorNevers && (isRefusal || !readsTime)) continue
            if (!readsTime && !watcher.canChangeUnder(transaction.footprint)) continue
            refuseIfViolated(index, never, watcher, transaction)
        }
        for (deletedId in transaction.deleted) refuseIfStillPointedAt(deletedId, transaction)
    }

    /**
     * A required reference holds the record the reference points at (Reference §12): a transaction that
     * deleted a record and leaves a record that still exists pointing at the deleted one through a
     * required reference is turned away, whatever the spec's own prohibitions say.
     */
    private fun refuseIfStillPointedAt(deletedId: Long, transaction: Transaction) {
        val deletedShape = system.instance(deletedId)?.shape ?: return
        for (holding in model.holdingFields(deletedShape)) {
            val stillPointing = recordsPointingThrough(holding, deletedId)
            if (stillPointing.isEmpty()) continue
            throw NeverViolation(RejectionBuilder(system, transaction, stillPointing).buildForRequiredReference(holding, deletedShape))
        }
    }

    private fun recordsPointingThrough(holding: HoldingField, deletedId: Long): List<Long> {
        system.ensureReferencing(holding.shape, holding.field, deletedId)
        return system.liveIds(holding.shape).filter { holderId ->
            (system.instance(holderId)?.fields?.get(holding.field) as? Value.VRef)?.id == deletedId
        }
    }

    private fun refuseIfViolated(index: Int, never: NeverDecl, watcher: ConditionWatcher, transaction: Transaction) {
        val violating = system.watchers.membersOf(watcher).toList()
        if (violating.isEmpty()) return
        throw NeverViolation(RejectionBuilder(system, transaction, violating).build(index + 1, never, watcher))
    }
}
