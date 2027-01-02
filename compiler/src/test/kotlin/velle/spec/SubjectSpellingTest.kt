package velle.spec

import velle.Parser
import velle.Printer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * An expression that reads the subject alone has one spelling, the one without `this`, so that a
 * test on the subject before a filter and a read of the subject inside it meet (Reference §10).
 * An expression that reads another record has none.
 */
class SubjectSpellingTest {

    private val shapeNames = setOf("Comment", "Member")

    private fun spelling(insideFilter: Boolean, boundNames: Set<String> = emptySet()) =
        SubjectSpelling(insideFilter, boundNames) { name -> name in shapeNames }

    private fun respelled(written: String, insideFilter: Boolean, boundNames: Set<String> = emptySet()): String? {
        val model = velle.Model(Parser.parse("shape Thread as act { probe: boolean = $written }"))
        val expression = model.membersOf("Thread").getValue("probe").derived!!.expr
        return spelling(insideFilter, boundNames).of(expression)?.let { onSubject -> Printer.expr(onSubject) }
    }

    private fun assertOneSpelling(withoutThis: String, withThis: String) {
        assertEquals(withoutThis, respelled(withoutThis, insideFilter = false), "outside a filter, as written")
        assertEquals(withoutThis, respelled(withThis, insideFilter = false), "outside a filter, on `this`")
        assertEquals(withoutThis, respelled(withThis, insideFilter = true), "inside a filter, on `this`")
        assertNull(respelled(withoutThis, insideFilter = true), "inside a filter a bare name is the filter's record's")
    }

    @Test
    fun `a path of the subject is spelled without this`() {
        assertOneSpelling("owner.name == \"Ada\"", "this.owner.name == \"Ada\"")
    }

    @Test
    fun `this on its own stays this`() {
        assertEquals("this is Member", respelled("this is Member", insideFilter = true))
    }

    @Test
    fun `each kind of expression is respelled through its parts`() {
        assertOneSpelling("not closed", "not this.closed")
        assertOneSpelling("-balance < 0", "-this.balance < 0")
        assertOneSpelling("owner is some", "this.owner is some")
        assertOneSpelling("if closed then title else subtitle", "if this.closed then this.title else this.subtitle")
        assertOneSpelling("length(title) > 3", "length(this.title) > 3")
        assertOneSpelling("title in [subtitle, \"x\"]", "this.title in [this.subtitle, \"x\"]")
        assertOneSpelling("first(comments by words).owner is some", "first(this.comments by words).owner is some")
        assertOneSpelling("count(comments where words == this.title) > 0", "count(this.comments where words == this.title) > 0")
        assertOneSpelling("exists (comments where words == \"\")", "exists (this.comments where words == \"\")")
        assertOneSpelling("exists Comment for owner", "exists Comment for this.owner")
        assertOneSpelling("(Comment for owner) is some", "(Comment for this.owner) is some")
        assertOneSpelling("(comments where words == \"\") is empty", "(this.comments where words == \"\") is empty")
        assertOneSpelling("title == \"re: \${subtitle}\"", "title == \"re: \${this.subtitle}\"".replace("title ==", "this.title =="))
    }

    @Test
    fun `a literal and a shape named as a collection read no record and are kept`() {
        assertEquals("count(Comment where words == \"\") > 0", respelled("count(Comment where words == \"\") > 0", insideFilter = true))
        assertEquals("today > 3", respelled("today > 3", insideFilter = true))
    }

    @Test
    fun `an expression that reads a bound name has no spelling on the subject`() {
        assertNull(respelled("comment.words == this.title", insideFilter = true, boundNames = setOf("comment")))
        assertNull(respelled("comment.words == title", insideFilter = false, boundNames = setOf("comment")))
    }

    @Test
    fun `this is kept on a name that is bound or read with the absent-tolerant dot`() {
        assertNull(respelled("this.comment == none", insideFilter = false, boundNames = setOf("comment")))
        assertNull(respelled("this?.owner == none", insideFilter = false))
    }

    @Test
    fun `a collection that names its records has no spelling on the subject`() {
        assertNull(respelled("exists (this.comments as comment where comment.words == \"\")", insideFilter = true))
    }

    @Test
    fun `a walk reads the subject outside a filter and the filter's record inside it`() {
        assertEquals("walk parent is some", respelled("(walk parent) is some", insideFilter = false))
        assertNull(respelled("(walk parent) is some", insideFilter = true))
    }
}
