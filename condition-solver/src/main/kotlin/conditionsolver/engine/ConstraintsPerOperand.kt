package conditionsolver.engine

import velle.Model
import velle.NeverDecl
import velle.RefName

/**
 * The spec as the refusal analysis reads it: a constraint over a union of shapes, such as `never (Content where views < 0)` beside
 * `shape Content = Post or Photo`, is read as one constraint over each operand, `never (Post where views < 0)` and
 * `never (Photo where views < 0)`, since a record of the union is a record of one operand. The operands' constraints stand in the place
 * of the union's, so every other constraint keeps the number it has in the spec. The runtime still numbers the union's constraint as the
 * spec does, so a refusal that the analysis finds under an operand's number is the refusal of the union's constraint.
 */
internal class ConstraintsPerOperand(private val model: Model) {

    /** One constraint the analysis reads, and the number of the spec's constraint it comes from, counted from 1. */
    private class ReadConstraint(val constraint: NeverDecl, val numberInTheSpec: Int)

    private val read: List<ReadConstraint> = model.nevers.withIndex().flatMap { (index, constraint) ->
        operandsOf(constraint).map { operandConstraint -> ReadConstraint(operandConstraint, index + 1) }
    }

    /** The spec with each constraint over a union read per operand; the spec itself when no constraint is over a union. */
    val readModel: Model =
        if (read.size == model.nevers.size) model
        else model.withDeclarations { declarations -> withConstraintsPerOperand(declarations) }

    /** The numbers, in [readModel], of the constraints that the spec's constraint numbered [numberInTheSpec] is read as. */
    fun readNumbersOf(numberInTheSpec: Int): Set<Int> =
        read.withIndex().filter { (_, constraint) -> constraint.numberInTheSpec == numberInTheSpec }.map { (index, _) -> index + 1 }.toSet()

    private fun operandsOf(constraint: NeverDecl): List<NeverDecl> {
        val target = constraint.target as? RefName ?: return listOf(constraint)
        if (constraint.requirement != null || !model.isStaticUnion(target.name)) return listOf(constraint)
        return model.basesOf(target.name).sorted().map { operand -> constraint.copy(target = RefName(operand, target.where)) }
    }

    /** [declarations] with each constraint over a union replaced, in its place, by the constraints over its operands. */
    private fun withConstraintsPerOperand(declarations: List<velle.Decl>): List<velle.Decl> = declarations.flatMap { declaration ->
        if (declaration is NeverDecl) operandsOf(declaration) else listOf(declaration)
    }
}
