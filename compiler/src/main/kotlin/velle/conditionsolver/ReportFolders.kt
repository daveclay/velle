package velle.conditionsolver

/**
 * The folders that the report commands read and write. Each path is relative to the root of the Velle repository, which is the
 * working directory of the Gradle task `conditionSolver` that runs the commands.
 */
internal object ReportFolders {
    /** The example systems of Velle, one folder per system. */
    const val VELLE_EXAMPLES = "examples"

    /** The example specs of the solver, which show the cases that the Velle examples do not have. */
    const val SOLVER_EXAMPLES = "compiler/src/test/resources/conditionsolver/examples"

    /** Mutated copies of Velle examples, each with one planted defect that the header of the copy describes. */
    const val MUTANTS = "compiler/src/test/resources/conditionsolver/mutants"

    /** The small spec that the command prints the conditions of when no spec is named. */
    const val SAMPLE_SPEC = "compiler/src/test/resources/conditionsolver/test.velle"

    /** The generated reports. The folder is under the build folder, so a report is never committed by accident. */
    const val REPORTS = "compiler/build/condition-solver-reports"
}
