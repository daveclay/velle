package conditionsolver.tableau

import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Not
import conditionsolver.conditions.Value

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
    fun read(e: Entry, termOf: (Value) -> Value?): TextTest? {
        val c = e.cond
        val compare = (if (c is Not) c.inner else c) as? Compare ?: return null
        val call = compare.left as? Call ?: return null
        val literal = (compare.right as? Literal)?.takeIf { it.kind == "boolean" } ?: return null
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        // The test holds when the comparison is `== true` or `!= false`, and the entry may sit under a `not`.
        val holds = (compare.op == CompareOp.EQ) == (literal.text == "true")
        val negated = (c is Not) == holds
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
        return TextTest(e, subject, kind, piece, !negated)
    }

    /** Whether the term is a text that the runtime tests: a text literal, or a stored value or call whose type is `text`. */
    private fun isText(term: Value): Boolean = when (term) {
        is Literal -> term.kind == "text"
        is conditionsolver.conditions.Field -> term.type.let { (if (it is velle.VType.Optional) it.inner else it) == velle.VType.Text }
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
        for (t in tests) {
            val r = Req(t.kind, t.piece, say(t.subject), t.entry)
            when {
                t.kind == PieceKind.BLANK -> if (t.positive) blank = blank ?: r else notBlank = notBlank ?: r
                t.positive -> must += r
                else -> mustNot += r
            }
        }
        // A text written with pieces that is the same text: a literal run at the start is a prefix, one at the end is a suffix, and every run is a part.
        for (m in members) {
            val join = (m as? Call)?.takeIf { it.isJoin } ?: continue
            val runs = join.args.map { (it as? Literal)?.takeIf { l -> l.kind == "text" }?.text }
            val who = say(join)
            runs.firstOrNull()?.let { must += Req(PieceKind.PREFIX, it, who, null) }
            runs.lastOrNull()?.let { must += Req(PieceKind.SUFFIX, it, who, null) }
            for (run in runs) if (run != null) must += Req(PieceKind.PART, run, who, null)
        }
        if (must.isEmpty() && blank == null && literal == null) return null

        fun said(r: Req) = "${r.who} would have to ${r.kind.must} \"${r.piece}\""
        fun clash(vararg reqs: Req?, reason: String) = TextClash(reqs.mapNotNull { it?.entry }.distinct(), reason)
        fun same(a: Req, b: Req) = if (a.who == b.who) "" else ", and the two are the same text"
        fun holds(kind: PieceKind, text: String, piece: String) = when (kind) {
            PieceKind.PREFIX -> text.startsWith(piece)
            PieceKind.SUFFIX -> text.endsWith(piece)
            PieceKind.PART -> text.contains(piece)
            PieceKind.BLANK -> text.isBlank()
        }

        // The text that is the literal: every piece that the text must have is checked against the literal, and so is every piece that the text must not have.
        if (literal != null) {
            val value = literal.text
            val shown = "\"$value\""
            for (r in must) if (!holds(r.kind, value, r.piece)) {
                return clash(r, reason = "${said(r)}, and the same text equals $shown, which does not ${r.kind.must} \"${r.piece}\"")
            }
            for (f in mustNot) if (holds(f.kind, value, f.piece)) {
                return clash(f, reason = "${f.who} must not ${f.kind.must} \"${f.piece}\", and the same text equals $shown, which ${f.kind.does} \"${f.piece}\"")
            }
            blank?.let { if (!value.isBlank()) return clash(it, reason = "${it.who} would have to be blank, and the same text equals $shown, which holds a character that is not whitespace") }
            notBlank?.let { if (value.isBlank()) return clash(it, reason = "${it.who} must not be blank, and the same text equals $shown, which is blank") }
        }

        // Two prefixes, or two suffixes, that the text must have: the shorter must begin or end the longer.
        for (kind in listOf(PieceKind.PREFIX, PieceKind.SUFFIX)) {
            val same = must.filter { it.kind == kind }
            for (i in same.indices) for (j in i + 1 until same.size) {
                val a = same[i]
                val c = same[j]
                val fits = if (kind == PieceKind.PREFIX) a.piece.startsWith(c.piece) || c.piece.startsWith(a.piece) else a.piece.endsWith(c.piece) || c.piece.endsWith(a.piece)
                if (!fits) {
                    return clash(a, c, reason = "${said(a)}, and ${said(c)}${same(a, c)}, but neither of \"${a.piece}\" and \"${c.piece}\" ${kind.does} the other")
                }
            }
        }

        // A piece that the text must have, and a piece that the text must not have, when the first piece holds the second.
        for (r in must) for (f in mustNot) {
            val breaks = when (f.kind) {
                PieceKind.PART -> r.piece.contains(f.piece)
                PieceKind.PREFIX -> r.kind == PieceKind.PREFIX && r.piece.startsWith(f.piece)
                PieceKind.SUFFIX -> r.kind == PieceKind.SUFFIX && r.piece.endsWith(f.piece)
                PieceKind.BLANK -> false
            }
            if (breaks) {
                val how = if (f.kind == PieceKind.PART) PieceKind.PART else f.kind
                return clash(r, f, reason = "${said(r)}, and ${f.who} must not ${f.kind.must} \"${f.piece}\"${same(r, f)}, but a text that ${r.kind.does} \"${r.piece}\" also ${how.does} \"${f.piece}\"")
            }
        }

        // A blank text holds nothing but whitespace, so a piece that the text must have cannot hold any other character.
        blank?.let { b ->
            must.firstOrNull { !it.piece.isBlank() }?.let { r ->
                return clash(b, r, reason = "${b.who} would have to be blank, which means that the text holds nothing but whitespace, and ${said(r)}${same(b, r)}, but \"${r.piece}\" holds a character that is not whitespace")
            }
        }
        return null
    }
}
