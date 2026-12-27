package velle.solver

import org.sosy_lab.common.ShutdownNotifier
import org.sosy_lab.common.configuration.Configuration
import org.sosy_lab.common.configuration.InvalidConfigurationException
import org.sosy_lab.common.log.LogManager
import org.sosy_lab.java_smt.SolverContextFactory
import org.sosy_lab.java_smt.SolverContextFactory.Solvers
import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.Formula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.Model
import org.sosy_lab.java_smt.api.StringFormula
import org.sosy_lab.java_smt.api.SolverContext
import org.sosy_lab.java_smt.api.SolverException
import org.sosy_lab.java_smt.api.SolverContext.ProverOptions
import java.nio.file.Path
import java.util.function.Consumer

/**
 * The one place the compiler starts the SMT solver it proves with: Z3, through JavaSMT, loaded
 * from the native files the compiler carries ([Z3NativeFiles]), with its work limited in solver
 * steps. Z3 counts its steps the same way on every run, so the same question gets the same answer
 * on every machine, however fast.
 */
object Solver {

    /** How many of Z3's steps one question may take before it is answered [Satisfiability.CouldNotTell]. */
    const val STEP_LIMIT = 200_000

    /** The machine the validator's questions are asked on: this one, unless a test names another. */
    private var questionPlatform: Platform? = null

    /** Why the solver cannot run on [questionPlatform], once a question has found out; null until then, or when it runs. */
    private var cannotStartOnThisMachine: SolverStart.CannotStart? = null

    /**
     * A solver of its own for one of the validator's questions, so that no answer depends on the questions asked before
     * it. The native files are unpacked and loaded once per process, by the first question; each later question costs one
     * fresh solver context. When the solver cannot run on this machine, every question throws [SolverUnavailable], and
     * the compiler stops with its message instead of checking the spec.
     */
    @Synchronized
    fun forOneQuestion(): RunningSolver {
        cannotStartOnThisMachine?.let { cannotStart -> throw SolverUnavailable(cannotStart.message) }
        return when (val start = start(questionPlatform ?: Platform.current())) {
            is SolverStart.Started -> start.solver
            is SolverStart.CannotStart -> {
                cannotStartOnThisMachine = start
                throw SolverUnavailable(start.message)
            }
        }
    }

    /** Whether the questions asked on this thread are answered [Satisfiability.CouldNotTell] without asking Z3. */
    private val answeringNothing: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    /**
     * Runs [work] with every question asked on this thread answered [Satisfiability.CouldNotTell], as if Z3 were gone.
     * The comparison of the engines uses it to measure which questions only Z3 settles, before Z3 leaves the compiler.
     */
    fun <T> answeringNothing(work: () -> T): T {
        val before = answeringNothing.get()
        answeringNothing.set(true)
        try {
            return work()
        } finally {
            answeringNothing.set(before)
        }
    }

    internal val isAnsweringNothing: Boolean get() = answeringNothing.get()

    /** While [measuringSteps] runs on a thread, the steps of every question asked on that thread, in the order asked. */
    private val stepsMeasured = ThreadLocal<MutableList<Long>?>()

    /** Runs [body] and gives, with its result, the steps each question asked on this thread took. It changes no answer. */
    internal fun <T> measuringSteps(body: () -> T): Pair<T, List<Long>> {
        val stepsOfEachQuestion = mutableListOf<Long>()
        stepsMeasured.set(stepsOfEachQuestion)
        try {
            return body() to stepsOfEachQuestion
        } finally {
            stepsMeasured.remove()
        }
    }

    /** Called by a solver after each question, with the steps it took. */
    internal fun questionTook(steps: Long) {
        stepsMeasured.get()?.add(steps)
    }

    /** Runs [body] with the validator's questions asked as on [platform], as a test of a machine the solver cannot run on does. */
    @Synchronized
    internal fun <T> askingAsOn(platform: Platform, body: () -> T): T {
        val platformBefore = questionPlatform
        questionPlatform = platform
        cannotStartOnThisMachine = null
        try {
            return body()
        } finally {
            questionPlatform = platformBefore
            cannotStartOnThisMachine = null
        }
    }

    fun start(platform: Platform = Platform.current(), stepLimit: Int = STEP_LIMIT): SolverStart {
        val nativeFolder = Z3NativeFiles.unpackedFolder(platform)
            ?: return SolverStart.CannotStart(SolverCannotStart.noLibraryFor(platform))
        return try {
            SolverStart.Started(RunningSolver(solverContext(nativeFolder, platform, stepLimit)))
        } catch (refusedContext: InvalidConfigurationException) {
            // JavaSMT reports a library that did not load as this exception, caused by the
            // UnsatisfiedLinkError of System.load. Any other cause is a fault in the compiler's own
            // configuration, which is not the machine's, and is thrown on.
            val loadFailure = refusedContext.cause as? UnsatisfiedLinkError ?: throw refusedContext
            SolverStart.CannotStart(SolverCannotStart.libraryDidNotLoad(platform, loadFailure.message))
        }
    }

    private fun solverContext(nativeFolder: Path, platform: Platform, stepLimit: Int): SolverContext {
        // Z3's `rlimit` counts solver steps, never seconds. JavaSMT passes it to every check through
        // its option solver.z3.furtherOptions.
        val configuration = Configuration.builder()
            .setOption("solver.z3.furtherOptions", "rlimit=$stepLimit")
            .build()
        val libraryLoader = Consumer<String> { requestedName ->
            System.load(Z3NativeFiles.libraryFile(nativeFolder, platform, requestedName).toAbsolutePath().toString())
        }
        return SolverContextFactory.createSolverContext(
            configuration,
            LogManager.createNullLogManager(),
            ShutdownNotifier.createDummy(),
            Solvers.Z3,
            libraryLoader,
        )
    }
}

/**
 * The solver cannot run on this machine, so the compiler cannot check any spec on it. Thrown by the first question the
 * validator asks; the command catches it and stops with [message] and the exit code for a machine that cannot run the
 * compiler. Nothing in the author's spec causes it.
 */
class SolverUnavailable(override val message: String) : RuntimeException(message)

/** Whether [Solver.start] started the solver on this machine. */
sealed interface SolverStart {
    class Started(val solver: RunningSolver) : SolverStart

    /** The solver cannot run on this machine, with a [message] for the author that names the machine and what it needs. */
    data class CannotStart(val message: String) : SolverStart
}

/** The answer to whether some conditions can all hold together. */
sealed interface Satisfiability {
    /** They can, and [exampleValues] gives a value for each name that shows it. */
    data class CanHold(val exampleValues: Map<String, Any>) : Satisfiability

    /** They never hold together. */
    data object NeverHolds : Satisfiability

    /** The solver reached its step limit before it could answer either way. */
    data object CouldNotTell : Satisfiability
}

/** A started solver. The conditions it is asked about are built with [formulas]. */
class RunningSolver internal constructor(private val context: SolverContext) : AutoCloseable {

    val formulas: FormulaManager get() = context.formulaManager

    /** Whether [conditions] can all hold together, each question asked of a prover of its own. */
    fun check(conditions: List<BooleanFormula>): Satisfiability =
        if (Solver.isAnsweringNothing) Satisfiability.CouldNotTell else context.newProverEnvironment(ProverOptions.GENERATE_MODELS).use { prover ->
            conditions.forEach { condition -> prover.addConstraint(condition) }
            try {
                if (prover.isUnsat) return Satisfiability.NeverHolds
                val exampleValues = prover.modelAssignments.associate { assignment -> assignment.name to assignment.value }
                Satisfiability.CanHold(exampleValues)
            } catch (spentStepLimit: InterruptedException) {
                // JavaSMT turns Z3's reason "canceled", which a spent rlimit gives, into this exception.
                Satisfiability.CouldNotTell
            } catch (unknownStatus: SolverException) {
                if (!saysTheStepLimitWasSpent(unknownStatus)) throw unknownStatus
                Satisfiability.CouldNotTell
            }
        }

    /**
     * Whether [conditions] can all hold together, with how many steps the solver took. When they can, the
     * example gives the value of each formula of [wanted] under its name, and nothing else.
     */
    fun ask(conditions: List<BooleanFormula>, wanted: Map<String, Formula>): Answered =
        if (Solver.isAnsweringNothing) Answered(Satisfiability.CouldNotTell, 0) else context.newProverEnvironment(ProverOptions.GENERATE_MODELS).use { prover ->
            conditions.forEach { condition -> prover.addConstraint(condition) }
            val satisfiability = try {
                if (prover.isUnsat) Satisfiability.NeverHolds
                else prover.model.use { model -> Satisfiability.CanHold(wanted.mapValues { (_, formula) -> valueIn(model, formula) }) }
            } catch (spentStepLimit: InterruptedException) {
                Satisfiability.CouldNotTell
            } catch (unknownStatus: SolverException) {
                if (!saysTheStepLimitWasSpent(unknownStatus)) throw unknownStatus
                Satisfiability.CouldNotTell
            }
            Answered(satisfiability, stepsSinceLastQuestion(prover.statistics)).also { answered -> Solver.questionTook(answered.steps) }
        }

    /** Whether [conditions] never hold together. "Could not tell" is not that answer. */
    fun neverHolds(conditions: List<BooleanFormula>): Boolean = ask(conditions, emptyMap()).satisfiability == Satisfiability.NeverHolds

    /**
     * Whether [unknownStatus] is Z3 answering "unknown" because the step limit was spent. Z3 gives a spent `rlimit`
     * one of two reasons: "canceled", which JavaSMT turns into an `InterruptedException`, and "max. resource limit
     * exceeded", which it leaves in this exception's message.
     */
    private fun saysTheStepLimitWasSpent(unknownStatus: SolverException): Boolean =
        unknownStatus.message.orEmpty().contains("resource limit exceeded")

    /**
     * The value [model] gives [formula]. Z3 may give a text as a joining of single characters, which JavaSMT does not
     * read as a value; it is read here, character by character. [Unassigned] when the model leaves the formula open.
     */
    private fun valueIn(model: Model, formula: Formula): Any {
        model.evaluate(formula)?.let { value -> return value }
        if (formula !is StringFormula) return Unassigned
        return JoinedCharacters.text(model.eval(formula).toString()) ?: Unassigned
    }

    /** Z3's count of steps so far, over every question this solver was asked; read after each question. */
    private var stepsCountedBefore: Long = 0

    /**
     * The steps one question took, the count its step limit is checked against. Z3 reports the steps of every
     * question asked of one solver as one running count, so a question's own are what the count grew by.
     */
    private fun stepsSinceLastQuestion(statistics: Map<String, String>): Long {
        val stepsCounted = statistics["rlimit count"]?.toLongOrNull() ?: return 0
        val stepsOfThisQuestion = stepsCounted - stepsCountedBefore
        stepsCountedBefore = stepsCounted
        return stepsOfThisQuestion
    }

    override fun close() = context.close()
}

/** The answer to [RunningSolver.ask], with the solver steps it took. */
data class Answered(val satisfiability: Satisfiability, val steps: Long)

/** The value of a wanted formula the solver's example left open: any value makes the example hold. */
data object Unassigned

/** The messages for a solver that cannot run on this machine. Nothing in the author's spec causes either. */
object SolverCannotStart {

    private const val WHERE_IT_RUNS =
        "It runs on macOS 15 or later on Apple and Intel processors, on Linux on x64 and arm64, and on Windows on x64."

    fun noLibraryFor(platform: Platform): String =
        "The Velle compiler cannot run on this machine, ${platform.wordsForAnAuthor}. " +
            "It proves a spec with the Z3 solver, which it carries for other machines only. $WHERE_IT_RUNS"

    fun libraryDidNotLoad(platform: Platform, systemReason: String?): String =
        "The Velle compiler cannot start the Z3 solver it proves a spec with on this machine, ${platform.wordsForAnAuthor}. " +
            "Nothing in the spec caused this. ${whatTheSolverNeeds(platform.operatingSystem)}\n" +
            "The system said: ${systemReason ?: "nothing more"}"

    private fun whatTheSolverNeeds(operatingSystem: OperatingSystem?): String = when (operatingSystem) {
        OperatingSystem.MACOS -> "On macOS the solver needs macOS 15 or later."
        OperatingSystem.LINUX -> "On Linux the solver needs glibc 2.38 or later, which Ubuntu 24.04 and later have."
        OperatingSystem.WINDOWS -> "On Windows the solver needs Microsoft's Visual C++ Redistributable for x64 installed."
        null -> WHERE_IT_RUNS
    }
}

/** A text Z3 prints as a joining of literals and single characters, `(str.++ (seq.unit (_ Char 101)) "rror")`. */
internal object JoinedCharacters {
    private val piece = Regex("""\(_ Char (\d+)\)|"((?:[^"]|"")*)"""")
    private val joining = Regex("""[\s()]|str\.\+\+|seq\.unit""")

    /** The text, or null when [printed] holds anything but literals and characters joined. */
    fun text(printed: String): String? {
        if (piece.replace(printed, "").replace(joining, "").isNotEmpty()) return null
        return piece.findAll(printed).joinToString("") { match ->
            match.groups[1]?.let { code -> String(Character.toChars(code.value.toInt())) } ?: match.groupValues[2].replace("\"\"", "\"")
        }
    }
}
