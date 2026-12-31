package velle.prover.tableau

import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Value

/*
 * Reasoning about the pieces that a text must, or must not, start with, end with, and contain.
 *
 * The equality reasoning (see Equalities.kt) joins the terms that are the same text into classes. This file keeps, for each class, what the tests
 * of the branch say about the one text that the class stands for:
 *
 * - the pieces that the text must start with, end with, and contain, which come from a test that holds (`code starts with "AB"`), and from a text
 *   written with pieces that is the same text (`label == "${prefix}-x"` makes "-x" a suffix, and a part of the text, of `label`);
 * - the pieces that the text must not start with, end with, or contain, which come from a test under a `not`;
 * - whether the text must be blank (`code is empty`, once the text is present), or must not be blank;
 * - the literal that the text equals, if the class holds one.
 *
 * Only whole literal pieces are read. The reasoning does not read a length, a change of case, or a pattern, so it never claims more than the pieces say.
 *
 * Absence is why the two kinds of test are not alike. A test that holds needs its text to be present, because the runtime reads a test on an absent
 * text as false. A test under a `not` holds for an absent text, so a forbidden piece matters only when the text is present, and the text is present
 * whenever the class holds a literal or a piece that the text must have. Every clash below compares a forbidden piece with a piece or a literal that
 * the text must have, so the text is always present when a clash is reported.
 *
 * A text is blank when it holds nothing but whitespace, as in the runtime (`isBlank`), so a blank text is not the same as the empty text: a blank text
 * may hold a space. A blank text clashes only with a piece that holds a character that is not whitespace.
 *
 * The step never makes a verdict `Possible`: a comparison that reads a text test is not read exactly (see `Tableau.isOpaque`), so a branch with such a test
 * ends as `NoClashFound`. The tableau has no step that builds an example from the pieces and so upgrades the verdict.
 */

/** What one text test asks of a text. */
internal enum class PieceKind(val must: String, val does: String) {
    PREFIX("start with", "starts with"),
    SUFFIX("end with", "ends with"),
    PART("contain", "contains"),
    BLANK("be blank", "is blank"),
}

/** One text test of the branch: [subject] must meet the test when [positive], and the test must not hold when it is not. */
internal class TextTest(val entry: Entry, val subject: Value, val kind: PieceKind, val piece: String, val positive: Boolean)

/** The reason that the pieces of a text clash, with the tests that the reason rests on. The equalities that join the text are added by the caller. */
internal class TextClash(val tests: List<Entry>, val reason: String)

internal object TextRequirements {
    /** The test that the entry holds, or null when the entry is not a test of a text against a literal piece, or `x is blank`. */
    fun read(entry: Entry, termOf: (Value) -> Value?): TextTest? {
        val condition = entry.cond
        val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return null
        val call = compare.left as? Call ?: return null
        val literal = (compare.right as? Literal)?.takeIf { it.kind == "boolean" } ?: return null
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        // The test holds when the comparison is `== true` or `!= false`, and the entry may sit under a `not`.
        val holds = (compare.op == CompareOp.EQ) == (literal.text == "true")
        val negated = (condition is Not) == holds
        val kind = when {
            call.isBlankTest -> PieceKind.BLANK
            call.textOperator == "starts with" -> PieceKind.PREFIX
            call.textOperator == "ends with" -> PieceKind.SUFFIX
            call.textOperator == "contains" -> PieceKind.PART
            else -> return null
        }
        val subject = termOf(call.args[0]) ?: return null
        if (!isText(subject)) return null
        val piece = if (kind == PieceKind.BLANK) "" else (call.args[1] as? Literal)?.takeIf { it.kind == "text" }?.text ?: return null
        return TextTest(entry, subject, kind, piece, !negated)
    }

    /** Whether the term is a text that the runtime tests: a text literal, or a stored value or call whose type is `text`. */
    private fun isText(term: Value): Boolean = when (term) {
        is Literal -> term.kind == "text"
        is velle.prover.conditions.Field -> term.type.let { (if (it is velle.VType.Optional) it.inner else it) == velle.VType.Text }
        is Call -> term.type.let { (if (it is velle.VType.Optional) it.inner else it) == velle.VType.Text }
        else -> false
    }

    /** A requirement on the text of a class: [who] is the text that the requirement was written about, and [entry] the test, or null for a joined text. */
    private class Req(val kind: PieceKind, val piece: String, val who: String, val entry: Entry?)

    /**
     * Looks for a clash among the tests of one class. [members] are the terms that are the same text, and [literal] is the literal that the class equals,
     * or null. [say] writes a value as the condition printer does.
     */
    fun clashOf(tests: List<TextTest>, members: List<Value>, literal: Literal?, say: (Value) -> String): TextClash? {
        val must = ArrayList<Req>()
        val mustNot = ArrayList<Req>()
        var blank: Req? = null
        var notBlank: Req? = null
        for (test in tests) {
            val requirement = Req(test.kind, test.piece, say(test.subject), test.entry)
            when {
                test.kind == PieceKind.BLANK -> if (test.positive) blank = blank ?: requirement else notBlank = notBlank ?: requirement
                test.positive -> must += requirement
                else -> mustNot += requirement
            }
        }
        // A text written with pieces that is the same text: a literal run at the start is a prefix, one at the end is a suffix, and every run is a part.
        for (member in members) {
            val join = (member as? Call)?.takeIf { it.isJoin } ?: continue
            val runs = join.args.map { argument -> (argument as? Literal)?.takeIf { it.kind == "text" }?.text }
            val who = say(join)
            runs.firstOrNull()?.let { must += Req(PieceKind.PREFIX, it, who, null) }
            runs.lastOrNull()?.let { must += Req(PieceKind.SUFFIX, it, who, null) }
            for (run in runs) if (run != null) must += Req(PieceKind.PART, run, who, null)
        }
        if (must.isEmpty() && blank == null && literal == null) return null
        if (literal != null) literalClash(literal, must, mustNot, blank, notBlank)?.let { return it }
        endsClash(must)?.let { return it }
        forbiddenClash(must, mustNot)?.let { return it }
        return blankClash(blank, must)
    }

    private fun said(requirement: Req) = "${requirement.who} would have to ${requirement.kind.must} \"${requirement.piece}\""

    private fun clash(vararg requirements: Req?, reason: String) = TextClash(requirements.mapNotNull { it?.entry }.distinct(), reason)

    private fun same(first: Req, second: Req) = if (first.who == second.who) "" else ", and the two are the same text"

    private fun holds(kind: PieceKind, text: String, piece: String) = when (kind) {
        PieceKind.PREFIX -> text.startsWith(piece)
        PieceKind.SUFFIX -> text.endsWith(piece)
        PieceKind.PART -> text.contains(piece)
        PieceKind.BLANK -> text.isBlank()
    }

    /** The text that is the literal: every piece that the text must have is checked against the literal, and so is every piece that the text must not have. */
    private fun literalClash(literal: Literal, must: List<Req>, mustNot: List<Req>, blank: Req?, notBlank: Req?): TextClash? {
        val value = literal.text
        val shown = "\"$value\""
        for (required in must) if (!holds(required.kind, value, required.piece)) {
            return clash(required, reason = "${said(required)}, and the same text equals $shown, which does not ${required.kind.must} \"${required.piece}\"")
        }
        for (forbidden in mustNot) if (holds(forbidden.kind, value, forbidden.piece)) {
            return clash(forbidden, reason = "${forbidden.who} must not ${forbidden.kind.must} \"${forbidden.piece}\", and the same text equals $shown, which ${forbidden.kind.does} \"${forbidden.piece}\"")
        }
        blank?.let { if (!value.isBlank()) return clash(it, reason = "${it.who} would have to be blank, and the same text equals $shown, which holds a character that is not whitespace") }
        notBlank?.let { if (value.isBlank()) return clash(it, reason = "${it.who} must not be blank, and the same text equals $shown, which is blank") }
        return null
    }

    /** Two prefixes, or two suffixes, that the text must have: the shorter must begin or end the longer. */
    private fun endsClash(must: List<Req>): TextClash? {
        for (kind in listOf(PieceKind.PREFIX, PieceKind.SUFFIX)) {
            val sameKind = must.filter { it.kind == kind }
            for (firstIndex in sameKind.indices) for (secondIndex in firstIndex + 1 until sameKind.size) {
                pairClash(kind, sameKind[firstIndex], sameKind[secondIndex])?.let { return it }
            }
        }
        return null
    }

    private fun pairClash(kind: PieceKind, first: Req, second: Req): TextClash? {
        val fits = if (kind == PieceKind.PREFIX) first.piece.startsWith(second.piece) || second.piece.startsWith(first.piece)
            else first.piece.endsWith(second.piece) || second.piece.endsWith(first.piece)
        if (fits) return null
        return clash(first, second, reason = "${said(first)}, and ${said(second)}${same(first, second)}, but neither of \"${first.piece}\" and \"${second.piece}\" ${kind.does} the other")
    }

    /** A piece that the text must have, and a piece that the text must not have, when the first piece holds the second. */
    private fun forbiddenClash(must: List<Req>, mustNot: List<Req>): TextClash? {
        for (required in must) for (forbidden in mustNot) {
            val breaks = when (forbidden.kind) {
                PieceKind.PART -> required.piece.contains(forbidden.piece)
                PieceKind.PREFIX -> required.kind == PieceKind.PREFIX && required.piece.startsWith(forbidden.piece)
                PieceKind.SUFFIX -> required.kind == PieceKind.SUFFIX && required.piece.endsWith(forbidden.piece)
                PieceKind.BLANK -> false
            }
            if (!breaks) continue
            val how = if (forbidden.kind == PieceKind.PART) PieceKind.PART else forbidden.kind
            return clash(
                required, forbidden,
                reason = "${said(required)}, and ${forbidden.who} must not ${forbidden.kind.must} \"${forbidden.piece}\"${same(required, forbidden)}, but a text that ${required.kind.does} \"${required.piece}\" also ${how.does} \"${forbidden.piece}\"",
            )
        }
        return null
    }

    /** A blank text holds nothing but whitespace, so a piece that the text must have cannot hold any other character. */
    private fun blankClash(blank: Req?, must: List<Req>): TextClash? {
        if (blank == null) return null
        val required = must.firstOrNull { !it.piece.isBlank() } ?: return null
        return clash(
            blank, required,
            reason = "${blank.who} would have to be blank, which means that the text holds nothing but whitespace, and ${said(required)}${same(blank, required)}, but \"${required.piece}\" holds a character that is not whitespace",
        )
    }
}
