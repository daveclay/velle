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
}

/** Gives a [ConditionEngine] for a spec. A library registers one under `META-INF/services/velle.proof.ConditionEngineProvider`. */
interface ConditionEngineProvider {
    fun engineFor(model: Model): ConditionEngine
}

/** Chooses the engine the validator asks. */
object ConditionEngines {
    private val provider: ConditionEngineProvider? by lazy {
        ServiceLoader.load(ConditionEngineProvider::class.java, ConditionEngineProvider::class.java.classLoader).firstOrNull()
    }

    /** The engine a library on the classpath gives for [model], or Z3 when no library gives one. */
    fun forModel(model: Model): ConditionEngine = provider?.engineFor(model) ?: Z3ConditionEngine(model)
}
