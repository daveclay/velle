package velle

/** One place in a spec that a message is about: the line a declaration or a field starts on, and that line as the author wrote it. */
data class PlaceInSpec(val line: Int, val written: String) {
    fun rendered(): String = "line $line: $written"
}

/**
 * Where each declaration of a spec is written, so that a message can say which lines its author goes to
 * (checks.md, "Where a message points"). A message names what it is about in the author's own words: a rule, a
 * shape, or a field between quotes, as 'CloseDormant' and 'Account.balance', and a prohibition by its body between
 * parentheses. [placesNamedIn] finds each such name in a message and gives the line it is declared on. A message
 * that names no declaration quotes what the author wrote, as 'tags == name' or an unknown name, and then the places
 * are the first lines of the spec that hold the quoted text.
 */
class PlacesInTheSpec(source: String) {
    private val sourceLines = source.lines()
    private val declarations = Parser.parseLocated(source)

    /** The places [message] names, each once, in the order of their lines. */
    fun placesNamedIn(message: String): List<PlaceInSpec> {
        val named = quotedName.findAll(message).flatMap { match -> placesOfQuoted(match.groupValues[1], match.groupValues[2]) }
        val prohibitions = declarations.filter { located -> isAProhibitionNamedIn(located.decl, message) }.map(::placeOf)
        val declared = (named + prohibitions).distinctBy { place -> place.line }.sortedBy { place -> place.line }.toList()
        return declared.ifEmpty { linesHoldingWhatIsQuotedIn(message) }
    }

    /** The first lines of the spec that hold a text [message] quotes, for a message that names no declaration. */
    private fun linesHoldingWhatIsQuotedIn(message: String): List<PlaceInSpec> {
        val quotedTexts = quoted.findAll(message).map { match -> match.groupValues[1].removeSuffix(" ...").trim() }.filter { text -> text.isNotEmpty() }.toList()
        val linesHoldingOne = sourceLines.indices.filter { index -> quotedTexts.any { text -> holds(withoutComment(sourceLines[index]), text) } }
        return linesHoldingOne.take(MOST_LINES_FOR_A_QUOTED_TEXT).map { index -> placeAt(index + 1) }
    }

    /** Whether [sourceLine] holds [text] as written: a single word is matched as a whole word, anything longer where it stands. */
    private fun holds(sourceLine: String, text: String): Boolean =
        if (wholeWord.matches(text)) Regex("\\b${Regex.escape(text)}\\b").containsMatchIn(sourceLine) else text in sourceLine

    private fun isAProhibitionNamedIn(declaration: Decl, message: String): Boolean =
        declaration is NeverDecl && "(${Printer.prohibitionBody(declaration)})" in message

    /** The places of a name between quotes: the declaration called [name], and the field [field] of it when one is named. */
    private fun placesOfQuoted(name: String, field: String): List<PlaceInSpec> {
        val declared = declarations.withIndex().filter { (_, located) -> nameOf(located.decl) == name }
        if (field.isEmpty()) return declared.map { (_, located) -> placeOf(located) }
        return declared.map { (position, located) -> placeOfField(position, field) ?: placeOf(located) }
    }

    private fun nameOf(declaration: Decl): String? = when (declaration) {
        is ShapeDecl -> declaration.name
        is RefinementDecl -> declaration.name
        is RuleDecl -> declaration.name
        is EnumDecl -> declaration.name
        else -> null
    }

    private fun placeOf(located: LocatedDecl): PlaceInSpec = placeAt(located.line)

    /** The line inside the declaration at [position] that declares [field], or null when no line of it does. */
    private fun placeOfField(position: Int, field: String): PlaceInSpec? {
        val firstLine = declarations[position].line
        val lineAfter = declarations.getOrNull(position + 1)?.line ?: (sourceLines.size + 1)
        val declaresTheField = Regex("""(^|[\s{(,])${Regex.escape(field)}\s*[:=](?!=)""")
        return (firstLine until lineAfter).firstOrNull { line -> declaresTheField.containsMatchIn(withoutComment(sourceLines[line - 1])) }?.let(::placeAt)
    }

    private fun placeAt(line: Int): PlaceInSpec = PlaceInSpec(line, withoutComment(sourceLines[line - 1]).trim().removeSuffix("{").trim())

    private fun withoutComment(sourceLine: String): String = sourceLine.substringBefore("--")

    private companion object {
        /** A message that quotes the author's text points at no more lines than this. */
        const val MOST_LINES_FOR_A_QUOTED_TEXT = 3

        /** Anything between quotes. */
        val quoted = Regex("'([^']+)'")

        val wholeWord = Regex("[A-Za-z_][A-Za-z0-9_]*")

        /** A declaration's name between quotes, with the field named after a dot when there is one. */
        val quotedName = Regex("""'([A-Z][A-Za-z0-9_]*)(?:\.([A-Za-z_][A-Za-z0-9_]*))?'""")
    }
}
