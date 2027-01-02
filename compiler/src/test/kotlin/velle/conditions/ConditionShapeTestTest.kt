package velle.conditions

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * A condition's own `is` test counts for everything the condition governs (Reference §10): the
 * properties of the refinement it defines, the body of a rule it triggers, and every refinement,
 * rule and `never` written over that refinement. `PostComment = Comment where target is Post`
 * reads `target.body` in each of those places, as `Ticket where closedBy is some` reads through
 * `closedBy`.
 */
class ConditionShapeTestTest {

    private val shapes = """
        shape Post as act { body: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Comment as act { target: one Content, pinned: boolean }
        shape Quote { of: one Comment, words: text }
    """.trimIndent()

    private fun specOf(declarations: String): String = shapes + "\n" + declarations.trimIndent()

    private fun codesOf(declarations: String): List<String> =
        Validator.validate(specOf(declarations)).map { diagnostic -> diagnostic.code }

    private fun accepted(result: CommitResult): Long {
        assertIs<CommitResult.Accepted>(result, "commit refused: $result")
        return result.id
    }

    // ── what the condition governs reads the shape its test shows ───────────────

    @Test
    fun `a property of a refinement reads the shape its condition's test shows`() {
        val spec = specOf("""
            shape PostComment = Comment where target is Post {
                quoted: text = target.body
            }
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val post = accepted(system.commit("Post", mapOf("body" to "hello")))
            val comment = accepted(system.commit("Comment", mapOf("target" to post, "pinned" to false)))
            assertEquals("hello", system.get(comment, "quoted"))
        }
    }

    @Test
    fun `the body of a rule over a refinement reads the shape the refinement's test shows`() {
        val spec = specOf("""
            shape PostComment = Comment where target is Post
            rule QuotePost when PostComment {
                Quote from { of: this, words: target.body }
            }
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val post = accepted(system.commit("Post", mapOf("body" to "hello")))
            val photo = accepted(system.commit("Photo", mapOf("caption" to "sunset")))
            accepted(system.commit("Comment", mapOf("target" to photo, "pinned" to false)))
            accepted(system.commit("Comment", mapOf("target" to post, "pinned" to false)))
            assertEquals(listOf<Any?>("hello"), system.instancesOf("Quote").map { quote -> system.get(quote, "words") })
        }
    }

    @Test
    fun `the body of a rule reads the shape its inline condition's test shows`() {
        val spec = specOf("""
            rule QuotePost when (Comment where target is Post) {
                Quote from { of: this, words: target.body }
            }
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val post = accepted(system.commit("Post", mapOf("body" to "hello")))
            val photo = accepted(system.commit("Photo", mapOf("caption" to "sunset")))
            accepted(system.commit("Comment", mapOf("target" to photo, "pinned" to false)))
            accepted(system.commit("Comment", mapOf("target" to post, "pinned" to false)))
            assertEquals(listOf<Any?>("hello"), system.instancesOf("Quote").map { quote -> system.get(quote, "words") })
        }
    }

    @Test
    fun `a refinement over a refinement reads the shape the first one's test shows`() {
        val spec = specOf("""
            shape PostComment = Comment where target is Post
            shape EmptyPostComment = PostComment where target.body == ""
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val emptyPost = accepted(system.commit("Post", mapOf("body" to "")))
            val photo = accepted(system.commit("Photo", mapOf("caption" to "sunset")))
            val onPhoto = accepted(system.commit("Comment", mapOf("target" to photo, "pinned" to false)))
            val onEmptyPost = accepted(system.commit("Comment", mapOf("target" to emptyPost, "pinned" to false)))
            assertEquals(false, system.isMember(onPhoto, "EmptyPostComment"))
            assertEquals(true, system.isMember(onEmptyPost, "EmptyPostComment"))
        }
    }

    @Test
    fun `a never over a refinement reads the shape the refinement's test shows`() {
        val spec = specOf("""
            shape PostComment = Comment where target is Post
            never (PostComment where target.body == "")
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val emptyPost = accepted(system.commit("Post", mapOf("body" to "")))
            val photo = accepted(system.commit("Photo", mapOf("caption" to "sunset")))
            accepted(system.commit("Comment", mapOf("target" to photo, "pinned" to false)))
            assertIs<CommitResult.Refused>(system.commit("Comment", mapOf("target" to emptyPost, "pinned" to false)))
        }
    }

    @Test
    fun `a property reads the operand left by its condition's 'is not' test`() {
        assertEquals(emptyList(), codesOf("""
            shape PostComment = Comment where target is not Photo {
                quoted: text = target.body
            }
        """))
    }

    @Test
    fun `a property reads the shape a test on 'this' in its condition shows`() {
        val spec = specOf("""
            shape PostContent = Content where this is Post {
                quoted: text = body
            }
        """)
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val post = accepted(system.commit("Post", mapOf("body" to "hello")))
            assertEquals("hello", system.get(post, "quoted"))
        }
    }

    @Test
    fun `a property reads the properties of the refinement its condition's test names`() {
        assertEquals(emptyList(), Validator.validate("""
            shape Post as act { body: text }
            shape WrittenPost = Post where body != "" {
                shout: text = body
            }
            shape Comment as act { target: one Post }
            shape WrittenPostComment = Comment where target is WrittenPost {
                quoted: text = target.shout
            }
        """.trimIndent()))
    }

    // ── what the condition's test does not show ─────────────────────────────────

    @Test
    fun `a test on one side of an 'or' in the condition shows nothing`() {
        assertEquals(listOf("F1"), codesOf("""
            shape NotedComment = Comment where target is Post or pinned {
                quoted: text = target.body
            }
        """))
    }

    @Test
    fun `the condition's test does not count for a field of the same name on a filter's record`() {
        assertEquals(listOf("F1"), Validator.validate("""
            shape Post as act { body: text }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Thread as act { target: one Content }
            shape Comment as act { target: one Content, thread: one Thread }
            shape PostThread = Thread where target is Post {
                emptyQuotes: integer = count(comments where target.body == "")
            }
        """.trimIndent()).map { diagnostic -> diagnostic.code })
    }

    @Test
    fun `the condition's test counts for the subject read with 'this' inside a filter`() {
        assertEquals(emptyList(), Validator.validate("""
            shape Post as act { body: text }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Thread as act { target: one Content }
            shape Comment as act { target: one Content, thread: one Thread, words: text }
            shape PostThread = Thread where target is Post {
                echoes: integer = count(comments where words == this.target.body)
            }
        """.trimIndent()))
    }

    // ── a rule of the same commit assigns the field the condition tested ────────

    private fun retargeting(rules: String): String = """
        shape Post as act { body: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Member as act { name: text }
        shape Comment as act { target: one Content, referrer: one Member? }
        shape Quote { of: one Comment, words: text }
        shape Retarget as act { comment: one Comment, to: one Content }
    """.trimIndent() + "\n" + rules.trimIndent()

    @Test
    fun `a rule that assigns the field another rule's condition tested is refused beside it, for a shape test and a presence test`() {
        // the body's read is licensed by the condition, and a sibling that could change the field first is V15's to refuse
        assertEquals(listOf("V15"), Validator.validate(retargeting("""
            rule Move when Retarget { comment.target = to }
            rule QuoteOnRetarget when (Retarget where comment.target is Post) { Quote from { of: comment, words: comment.target.body } }
        """)).map { diagnostic -> diagnostic.code })
        assertEquals(listOf("V15"), Validator.validate(retargeting("""
            rule Clear when Retarget { comment.referrer = none }
            rule QuoteOnRetarget when (Retarget where comment.referrer is some) { Quote from { of: comment, words: comment.referrer.name } }
        """)).map { diagnostic -> diagnostic.code })
    }
}
