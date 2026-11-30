package velle.proofrun

import velle.CommitCallback
import velle.CommitSet
import velle.MemoryStore
import velle.Model
import velle.StateResolver
import velle.StoreKey
import velle.TickMemory
import java.time.Instant

/** One change a store was handed: a transaction's commit set, or the moment a schedule ran. */
internal sealed interface StoreEvent {
    data class Committed(val commitSet: CommitSet) : StoreEvent
    data class Ticked(val schedule: String, val moment: Instant) : StoreEvent
}

/**
 * An in-memory store rebuilt from the changes a path of the exploration made, so that each branch starts from
 * the state its path left. A [MemoryStore] mints its keys from one counter, so handing it the same changes in
 * the same order gives every record the key it had on the path. [beforeCommit] hears each commit set before
 * the store applies it, while the runtime's transaction is still open.
 */
internal class ReplayedStore private constructor(
    private val memory: MemoryStore,
    history: List<StoreEvent>,
    private val beforeCommit: (CommitSet) -> Unit,
) : StateResolver by memory, TickMemory, CommitCallback {

    constructor(model: Model, history: List<StoreEvent>, beforeCommit: (CommitSet) -> Unit) :
        this(MemoryStore(model), history, beforeCommit)

    /** The changes of the path, then every change made since this store was built. */
    val events: MutableList<StoreEvent> = history.toMutableList()

    init {
        for (event in history) replay(event)
    }

    private fun replay(event: StoreEvent) {
        when (event) {
            is StoreEvent.Committed -> memory.onCommit(event.commitSet)
            is StoreEvent.Ticked -> memory.persistTick(event.schedule, event.moment)
        }
    }

    override fun onCommit(commit: CommitSet): List<StoreKey> {
        beforeCommit(commit)
        events.add(StoreEvent.Committed(commit))
        return memory.onCommit(commit)
    }

    override fun latestTick(schedule: String): Instant? = memory.latestTick(schedule)

    override fun persistTick(schedule: String, moment: Instant) {
        events.add(StoreEvent.Ticked(schedule, moment))
        memory.persistTick(schedule, moment)
    }
}
