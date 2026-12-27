package velle.proof

import velle.Model
import velle.RuleDecl
import velle.translation.ConditionAnswer
import velle.translation.ConditionQuestion
import velle.translation.TakingIn
import velle.translation.Z3ConditionEngine
import java.util.ServiceLoader

/**
 * The engine that answers the questions the validator asks about conditions over one record. [velle.translation.ConditionProver]
 * asks each question of the engine once and keeps the answer.
 *
 * The compiler carries one engine, Z3 ([Z3ConditionEngine]). A library on the classpath may give another engine through
 * [ConditionEngineProvider], as an extension type library gives a type, and the validator then asks that engine.
 */
interface ConditionEngine {
    /** Can every condition of [question] hold for one record of its base shape? */
    fun canAllHold(question: ConditionQuestion): ConditionAnswer

    /**
     * Can the condition of [rule] still hold for its record after the body commits? Proven means the firing takes the
     * record out of the rule's condition.
     */
    fun staysInItsCondition(rule: RuleDecl): ConditionAnswer

    /**
     * Can firing [rule] take its own record into the condition of [entered], when the record was outside that
     * condition before the body and, with [chosenWith] given, in the condition of [chosenWith] at the commit?
     */
    fun canTakeItsOwnRecordInto(rule: RuleDecl, entered: RuleDecl, chosenWith: RuleDecl?): TakingIn

    /**
     * Can the write that [question] names meet a member of the refinement whose gate forbids the write, in a state of
     * the books that the requests and the rules can produce? An engine that does not answer says [GateVerdict.NotAsked].
     */
    fun gateVerdict(question: GateQuestion): GateVerdict = GateVerdict.NotAsked

    /**
     * Does a firing of the rule that [question] names end its transaction in a state that the constraint forbids, in a
     * state of the books that the requests and the rules can produce? An engine that does not answer says
     * [ConstraintVerdict.NotAsked].
     */
    fun constraintVerdict(question: RuleAgainstConstraint): ConstraintVerdict = ConstraintVerdict.NotAsked
}

/** Gives a [ConditionEngine] for a spec. A library registers one under `META-INF/services/velle.proof.ConditionEngineProvider`. */
interface ConditionEngineProvider {
    /** The engine for [model], which searches for a sequence of requests that reaches a failure within [searchLength]. */
    fun engineFor(model: Model, searchLength: WitnessSearchLength): ConditionEngine
}

/** Chooses the engine the validator asks. */
object ConditionEngines {
    private val provider: ConditionEngineProvider? by lazy {
        ServiceLoader.load(ConditionEngineProvider::class.java, ConditionEngineProvider::class.java.classLoader).firstOrNull()
    }

    private val searchLength: ThreadLocal<WitnessSearchLength> = ThreadLocal.withInitial { WitnessSearchLength.SHORT }

    /** The engine a library on the classpath gives for [model], or Z3 when no library gives one. */
    fun forModel(model: Model): ConditionEngine = provider?.engineFor(model, searchLength.get()) ?: Z3ConditionEngine(model)

    /** Runs [work] with every engine made on this thread searching within [length], as `velle validate --search-longer` asks. */
    fun <T> searching(length: WitnessSearchLength, work: () -> T): T {
        val before = searchLength.get()
        searchLength.set(length)
        try {
            return work()
        } finally {
            searchLength.set(before)
        }
    }
}
