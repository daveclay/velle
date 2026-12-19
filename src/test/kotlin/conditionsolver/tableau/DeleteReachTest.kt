package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertIs
import velle.IsExpr
import velle.Printer

/**
 * The question of whether `delete task` in the rule `ApplyCancel` of Velle's peptides example reaches a record of a given shape. The question
 * once threw a ClassCastException, because the expansion of a condition that was already expanded cast a derived property to a field.
 */
class DeleteReachTest {
    private val model = loadModel(File("../velle/examples/peptides/peptides.velle"))
    private val conditions = Conditions(model)

    private fun reaches(name: String): Verdict {
        val rule = model.rules.getValue("ApplyCancel")
        val site = model.deleteSites.first { it.rule.name == "ApplyCancel" }
        val predicate = IsExpr(site.stmt.target, "refinement", name)
        val fires = conditions.expanded(conditions.resolve(rule.condition))
        val member = conditions.expanded(conditions.writtenCondition(predicate, "ApplicableCancel"))
        return Tableau(conditions, prohibitionUse = ProhibitionUse.OFF).canAllHold("CancelTask", listOf(fires, member))
    }

    @Test
    fun `a task that is done cannot be reached because the rule needs a task that is not done`() {
        assertIs<Verdict.Contradictory>(reaches("DoneTask"))
    }

    @Test
    fun `an open task can be reached`() {
        assertIs<Verdict.Possible>(reaches("OpenTask"))
    }

    @Test
    fun `an overdue task can be reached`() {
        assertIs<Verdict.Possible>(reaches("OverdueTask"))
    }
}
