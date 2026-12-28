package velle.proof

import velle.Model
import velle.RuleDecl
import java.util.ServiceLoader

/**
 * The engine that answers the questions the validator asks about conditions over one record. [velle.proof.ConditionProver]
 * asks each question of the engine once and keeps the answer.
 *
 * The engine is the prover, which the module `condition-solver` gives through [ConditionEngineProvider], as an
 * extension type library gives a type. The compiler depends on that module at run time only, so the compiler's own
 * code knows the prover through this interface alone.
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

    /** The engine a library on the classpath gives for [model]. Velle cannot check a spec without one. */
    fun forModel(model: Model): ConditionEngine {
        val found = provider ?: error("Velle found no prover on its classpath: the module condition-solver registers one under " +
            "META-INF/services/velle.proof.ConditionEngineProvider, and every build of Velle carries it")
        return found.engineFor(model, searchLength.get())
    }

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
