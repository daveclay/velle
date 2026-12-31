package velle.prover.tableau

/** One reason, and how many times the reason was counted. */
data class ReasonCount(val reason: String, val count: Int)

/**
 * How many times each reason was counted, in the order that the reasons were first counted. A [ReasonTally] counts the reasons
 * while a search runs and gives a [ReasonCounts] at the end.
 */
class ReasonCounts private constructor(private val countByReason: LinkedHashMap<String, Int>) {
    /** No reason counted. */
    constructor() : this(LinkedHashMap())

    /** Every reason with its count, in the order that the reasons were first counted. */
    val counts: List<ReasonCount> get() = countByReason.map { (reason, count) -> ReasonCount(reason, count) }

    /** The sum of the counts of every reason. */
    val total: Int get() = countByReason.values.sum()

    fun isEmpty(): Boolean = countByReason.isEmpty()

    fun isNotEmpty(): Boolean = countByReason.isNotEmpty()

    /** How many times [reason] was counted, or 0 when the reason was never counted. */
    fun countOf(reason: String): Int = countByReason[reason] ?: 0

    /** The reason counted most often, the first of them when several tie, or null when no reason was counted. */
    fun mostCommon(): ReasonCount? = counts.maxByOrNull { reasonCount -> reasonCount.count }

    /** The [limit] reasons counted most often, the most common first, and in the order of first counting when two tie. */
    fun mostCommon(limit: Int): List<ReasonCount> = counts.sortedByDescending { reasonCount -> reasonCount.count }.take(limit)

    /**
     * The counts of this tally less the counts of [earlier], for the reasons of this tally, in their order. A reason whose count is
     * unchanged is left out.
     */
    operator fun minus(earlier: ReasonCounts): ReasonCounts {
        val difference = LinkedHashMap<String, Int>()
        for ((reason, count) in countByReason) {
            val changed = count - earlier.countOf(reason)
            if (changed != 0) difference[reason] = changed
        }
        return ReasonCounts(difference)
    }

    override fun equals(other: Any?): Boolean = other is ReasonCounts && other.countByReason == countByReason

    override fun hashCode(): Int = countByReason.hashCode()

    override fun toString(): String = countByReason.toString()

    companion object {
        /** The counts of every one of [all] added up, each reason in the order that the reason first appears. */
        fun sumOf(all: List<ReasonCounts>): ReasonCounts {
            val sum = LinkedHashMap<String, Int>()
            for (reasonCounts in all) for ((reason, count) in reasonCounts.countByReason) sum.merge(reason, count, Int::plus)
            return ReasonCounts(sum)
        }

        /** The counts that a tally kept, in the order of the reasons' text. */
        internal fun sortedByReason(countByReason: Map<String, Int>): ReasonCounts = ReasonCounts(LinkedHashMap(countByReason.toSortedMap()))
    }
}

/** Counts reasons while a search runs. */
class ReasonTally {
    private val countByReason = HashMap<String, Int>()

    /** Counts [reason] once more. */
    fun count(reason: String) {
        countByReason.merge(reason, 1, Int::plus)
    }

    fun isNotEmpty(): Boolean = countByReason.isNotEmpty()

    /** The counts so far, in the order of the reasons' text. */
    fun counts(): ReasonCounts = ReasonCounts.sortedByReason(countByReason)
}
