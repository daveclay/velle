package velle.conditions

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a test shows holds for the record it was made on and for no other (Reference §10). Inside a
 * filter's `where` a bare name is a field of the filter's record and `this` is the subject, so
 * `owner is some` made on a thread says nothing of the `owner` of a comment in it, and the other
 * way round. The same goes for `target is Post`, for a refinement's or a rule's own condition, and
 * for a walk's `until`, which is asked of each record the walk reaches.
 */
class TestOnAnotherRecordTest {

    private val presenceShapes = """
        shape Member as act { name: text }
        shape Thread as act { owner: one Member?, reviewer: one Member? }
        shape Comment as act { owner: one Member?, thread: one Thread, words: text }
        shape Answer as act { owner: one Member?, comment: one Comment, words: text }
    """.trimIndent()

    private val unionShapes = """
        shape Post as act { body: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Thread as act { target: one Content }
        shape Comment as act { target: one Content, thread: one Thread, words: text }
    """.trimIndent()

    private fun codesOf(shapes: String, declarations: String): List<String> =
        Validator.validate(shapes + "\n" + declarations.trimIndent()).map { diagnostic -> diagnostic.code }

    // ── a test on the subject, a read on the filter's record ────────────────────

    @Test
    fun `a presence test on the subject does not license a read through the filter record's field of that name`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            shape ThreadOfAda = Thread where owner is some and exists (comments where owner.name == "Ada")
        """))
    }

    @Test
    fun `a shape test on the subject does not narrow the filter record's field of that name`() {
        assertEquals(listOf("F1"), codesOf(unionShapes, """
            shape ThreadWithEmptyComment = Thread where target is Post and exists (comments where target.body == "")
        """))
    }

    @Test
    fun `a refinement's own presence test does not license a read through the filter record's field of that name`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            shape OwnedThread = Thread where owner is some {
                fromAda: integer = count(comments where owner.name == "Ada")
            }
        """))
    }

    @Test
    fun `a rule's own presence test does not license a read through the filter record's field of that name`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            shape Tally { of: one Thread, fromAda: integer }
            rule TallyOwned when (Thread where owner is some) {
                Tally from { of: this, fromAda: count(comments where owner.name == "Ada") }
            }
        """))
    }

    // ── a test on the filter's record, a read on another record ─────────────────

    @Test
    fun `a presence test on the filter's record does not license a read through the subject's field of that name`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            shape ThreadOfAda = Thread where exists (comments where owner is some and this.owner.name == "Ada")
        """))
    }

    @Test
    fun `a presence test on the filter's record does not license a read through a nested filter record's field of that name`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            shape ThreadOfAda = Thread where exists (comments where owner is some and exists (answers where owner.name == "Ada"))
        """))
    }

    @Test
    fun `a test on the filter's record is not matched against a constraint on the subject`() {
        assertEquals(listOf("V11"), codesOf(presenceShapes, """
            never (Thread where owner is some and reviewer is none)
            shape ThreadReviewedByAda = Thread where exists (comments where owner is some and this.reviewer.name == "Ada")
        """))
    }

    @Test
    fun `a test on the subject's field does not license a read through a filter's record named as that field is`() {
        assertEquals(listOf("V11"), codesOf("""
            shape Member as act { name: text, reviewer: one Member? }
            shape Thread as act { owner: one Member }
            shape Comment as act { reviewer: one Member?, thread: one Thread }
        """.trimIndent(), """
            shape ThreadReviewedByAda = Thread where owner.reviewer is some and exists (comments as owner where owner.reviewer.name == "Ada")
        """))
    }

    @Test
    fun `the refusal of a read through the subject's field inside a filter spells the read that is absent when the field is`() {
        val refusals = Validator.validate(presenceShapes + "\n" + """
            shape ThreadOfAda = Thread where exists (comments where this.owner.name == "Ada")
        """.trimIndent())
        assertEquals(
            listOf("'this.owner.name' reads through 'this.owner', which may be absent; test 'this.owner is some' first, " +
                "or write 'this.owner?.name' to read absent when it is (Reference §10)"),
            refusals.map { refusal -> refusal.message },
        )
    }

    @Test
    fun `a test on a named record does not license a read through a nested filter's record given the same name`() {
        assertEquals(listOf("V11"), codesOf("""
            shape Member as act { name: text, reviewer: one Member? }
            shape Thread as act { title: text }
            shape Comment as act { owner: one Member, thread: one Thread }
            shape Answer as act { reviewer: one Member?, comment: one Comment }
        """.trimIndent(), """
            shape ThreadAnsweredForAda = Thread where exists (comments as item where item.owner.reviewer is some and exists (item.answers as item where item.reviewer.name == "Ada"))
        """))
    }

    // ── a walk's `until` is asked of each record the walk reaches ───────────────

    private val chainShapes = """
        shape Person as act { name: text, boss: one Person?, mentor: one Person? }
    """.trimIndent()

    @Test
    fun `a refinement's own presence test does not license a read on a record its walk reaches`() {
        assertEquals(listOf("V11"), codesOf(chainShapes, """
            shape Mentored = Person where mentor is some {
                underAda: one Person? = walk boss until mentor.name == "Ada"
            }
        """))
    }

    @Test
    fun `a governing presence test does not license a read on a record a walk reaches`() {
        assertEquals(listOf("V11"), codesOf(chainShapes, """
            shape Chain = Person {
                underAda: one Person? = if mentor is some then (walk boss until mentor.name == "Ada") else none
            }
        """))
    }

    // ── what stays licensed: the test and the read name the same record ─────────

    @Test
    fun `a test on the subject licenses a read of the subject inside a filter`() {
        assertEquals(emptyList(), codesOf(presenceShapes, """
            shape ThreadQuotingOwner = Thread where owner is some and exists (comments where words == this.owner.name)
        """))
        assertEquals(emptyList(), codesOf(unionShapes, """
            shape ThreadQuoted = Thread where target is Post and exists (comments where words == this.target.body)
        """))
    }

    @Test
    fun `a refinement's own test licenses a read of the subject inside a filter`() {
        assertEquals(emptyList(), codesOf(presenceShapes, """
            shape OwnedThread = Thread where owner is some {
                quotingOwner: integer = count(comments where words == this.owner.name)
            }
        """))
    }

    @Test
    fun `a test inside a filter licenses a read of the record it was made on`() {
        assertEquals(emptyList(), codesOf(presenceShapes, """
            shape ThreadOfAda = Thread where exists (comments where owner is some and owner.name == "Ada")
            shape ThreadOwnedByAda = Thread where exists (comments where this.owner is some and this.owner.name == "Ada")
        """))
        assertEquals(emptyList(), codesOf(unionShapes, """
            shape ThreadWithEmptyComment = Thread where exists (comments where target is Post and target.body == "")
        """))
    }

    @Test
    fun `a test on a named record licenses a read of it inside a nested filter`() {
        assertEquals(emptyList(), codesOf(presenceShapes, """
            shape ThreadEchoed = Thread where exists (comments as comment where comment.owner is some and exists (comment.answers where words == comment.owner.name))
        """))
    }

    @Test
    fun `a constraint on the subject is matched against a test on the subject from inside a filter`() {
        assertEquals(emptyList(), codesOf(presenceShapes, """
            never (Thread where owner is some and reviewer is none)
            shape ThreadReviewedByAda = Thread where owner is some and exists (comments where words == this.reviewer.name)
        """))
    }

    // ── a test on an expression that reads the subject alone ────────────────────

    @Test
    fun `a test on a selection from the subject licenses the same selection read inside a filter`() {
        val shapes = """
            shape Member as act { name: text }
            shape Thread as act { title: text }
            shape Comment as act { owner: one Member?, thread: one Thread, words: text }
        """.trimIndent()
        assertEquals(emptyList(), codesOf(shapes, """
            shape ThreadEchoingFirst = Thread where first(this.comments by words).owner is some and exists (comments where words == first(this.comments by words).owner.name)
        """))
        // outside the filter the thread's comments are read by the bare name too
        assertEquals(emptyList(), codesOf(shapes, """
            shape ThreadEchoingFirst = Thread where first(comments by words).owner is some and exists (comments where words == first(this.comments by words).owner.name)
        """))
    }

    @Test
    fun `a test on a selection from the filter's record does not license a selection from the subject`() {
        assertEquals(listOf("V11"), codesOf("""
            shape Member as act { name: text }
            shape Thread as act { title: text, parent: one Thread? }
            shape Comment as act { owner: one Member?, thread: one Thread, words: text }
        """.trimIndent(), """
            shape ThreadUnderEcho = Thread where first(comments by words).owner is some and exists (threads where title == first(comments by words).owner.name)
        """))
    }

    @Test
    fun `a comparison on the subject written inside a filter is matched against a constraint on the subject`() {
        val shapes = """
            shape Member as act { name: text }
            shape Thread as act { state: text, reviewer: one Member? }
            shape Comment as act { thread: one Thread, words: text }
            never (Thread where state == "reviewed" and reviewer is none)
        """.trimIndent()
        assertEquals(emptyList(), codesOf(shapes, """
            shape ThreadQuotingReviewer = Thread where exists (comments where this.state == "reviewed" and words == this.reviewer.name)
        """))
        assertEquals(emptyList(), codesOf(shapes, """
            shape ThreadQuotingReviewer = Thread where state == "reviewed" and exists (comments where words == this.reviewer.name)
        """))
    }

    @Test
    fun `a comparison that reads the filter's record is not matched against a constraint on the subject`() {
        assertEquals(listOf("V11"), codesOf("""
            shape Member as act { name: text }
            shape Thread as act { state: text, reviewer: one Member? }
            shape Comment as act { thread: one Thread, state: text, words: text }
            never (Thread where state == "reviewed" and reviewer is none)
        """.trimIndent(), """
            shape ThreadQuotingReviewer = Thread where exists (comments where state == "reviewed" and words == this.reviewer.name)
        """))
    }
}
