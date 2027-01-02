package velle.shapes

import velle.*
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Adversarial probes of a static union (Reference §9), one per case of the
 * union stress pass (OQ44): the checks that reason per operand, narrowing to
 * the rest of a union, a walk through a union-typed field, the diagrams.
 */
class UnionStressTest {

    private fun diags(source: String): List<Diagnostic> = Validator.validate(source)
    private fun codes(source: String): List<String> = diags(source).map { it.code }

    private fun system(source: String): VelleSystem {
        val d = diags(source)
        check(d.isEmpty()) { d.toString() }
        return VelleSystem(Model(Parser.parse(source)))
    }

    private fun VelleSystem.mustCommit(
        shape: String,
        fields: Map<String, Any?>,
        parts: Map<String, List<Map<String, Any?>>> = emptyMap(),
    ): Long {
        val r = commit(shape, fields, parts)
        return assertIs<CommitResult.Accepted>(r, "commit of $shape refused: $r").id
    }

    private val content = """
        shape Member as act { name: text unique }
        shape Post as act { author: one Member, body: text }
        shape Photo as act { author: one Member, caption: text }
        shape Content = Post or Photo
    """.trimIndent()

    // ── runtime ──────────────────────────────────────────────────────────────

    @Test
    fun `a union-typed edge set holds records of each operand, and each operand gets the inverse`() {
        val sys = system(content + "\nshape Collection as act { name: text, items: many Content }")
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            val post = sys.mustCommit("Post", mapOf("author" to ada, "body" to "hello"))
            val photo = sys.mustCommit("Photo", mapOf("author" to ada, "caption" to "sunset"))
            val album = sys.mustCommit("Collection", mapOf("name" to "mine", "items" to listOf(post, photo)))
            assertEquals(setOf(post, photo), (sys.get(album, "items") as List<*>).toSet())
            assertEquals(listOf(album), sys.get(post, "collections"))
            assertEquals(listOf(album), sys.get(photo, "collections"))
            val outside = sys.commit("Collection", mapOf("name" to "no", "items" to listOf(ada)))
            assertTrue(assertIs<CommitResult.Refused>(outside).reason.startsWith("type:"), outside.toString())
        }
    }

    @Test
    fun `a closure over the inverse of a union-typed field fills the part's reference with the new operand`() {
        val sys = system("""
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text } with comments
            shape Photo as act { author: one Member, caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content, note: text }
        """.trimIndent())
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            val post = sys.mustCommit("Post", mapOf("author" to ada, "body" to "hello"), mapOf("comments" to listOf(mapOf("note" to "first"))))
            val comment = sys.instancesOf("Comment").single()
            assertEquals(post, sys.get(comment, "target"))
            assertEquals(listOf(comment), sys.get(post, "comments"))
        }
    }

    @Test
    fun `a nested part under a union-typed closure edge lands with its own union-typed reference and the read back`() {
        // OQ133: the first level rides the inverse of `Comment.target: one Content`, the
        // nested level the inverse of `Reaction.comment`; a reaction also names a
        // photo already on the books through `about: one Content`
        val sys = system("""
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text } with { comments with { reactions } }
            shape Photo as act { author: one Member, caption: text }
            shape Content = Post or Photo
            shape Comment { target: one Content, note: text }
            shape Reaction { comment: one Comment, by: one Member, about: one Content }
        """.trimIndent())
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            val photo = sys.mustCommit("Photo", mapOf("author" to ada, "caption" to "sunset"))
            val post = sys.mustCommit(
                "Post",
                mapOf("author" to ada, "body" to "hello"),
                mapOf("comments" to listOf(mapOf("note" to "first", "reactions" to listOf(mapOf("by" to ada, "about" to photo))))),
            )
            val comment = sys.instancesOf("Comment").single()
            val reaction = sys.instancesOf("Reaction").single()
            assertEquals(post, sys.get(comment, "target"), "the union-typed back-reference holds the new post")
            assertEquals(comment, sys.get(reaction, "comment"), "the nested back-reference holds the new comment")
            assertEquals(photo, sys.get(reaction, "about"), "the nested part's own union-typed reference holds the photo named")
            assertEquals(listOf(comment), sys.get(post, "comments"))
            assertEquals(listOf(reaction), sys.get(comment, "reactions"))
            assertEquals(listOf(reaction), sys.get(photo, "reactions"), "the photo's inverse of `about` sees the nested part")
            assertEquals(emptyList<Long>(), sys.get(post, "reactions"), "the post's inverse of `about` sees nothing")
            val stranger = sys.commit("Post", mapOf("author" to ada, "body" to "no"),
                mapOf("comments" to listOf(mapOf("note" to "x", "reactions" to listOf(mapOf("by" to ada, "about" to ada))))))
            assertTrue(assertIs<CommitResult.Refused>(stranger).reason.startsWith("type:"), "a member is no Content: $stranger")
        }
    }

    @Test
    fun `a nested part whose back-reference is union-typed is filled with the new record of the level above`() {
        // OQ133: `reactions` on a comment is the inverse of `Reaction.subject: one Reactable`,
        // a union of the comment and the post; the nested level fills `subject` with the comment
        val sys = system("""
            shape Post as act { body: text } with { comments with { reactions } }
            shape Comment { post: one Post, note: text }
            shape Reactable = Comment or Post
            shape Reaction { subject: one Reactable, emoji: text }
        """.trimIndent())
        sys.scope {
            val post = sys.mustCommit(
                "Post",
                mapOf("body" to "hello"),
                mapOf("comments" to listOf(mapOf("note" to "first", "reactions" to listOf(mapOf("emoji" to "+1"), mapOf("emoji" to "-1"))))),
            )
            val comment = sys.instancesOf("Comment").single()
            val reactions = sys.instancesOf("Reaction")
            assertEquals(2, reactions.size)
            reactions.forEach { assertEquals(comment, sys.get(it, "subject"), "the union-typed back-reference holds the new comment") }
            assertEquals(reactions.toSet(), (sys.get(comment, "reactions") as List<*>).toSet())
            assertEquals(emptyList<Long>(), sys.get(post, "reactions"), "the post is a Reactable too, and nothing points at it")
        }
    }

    @Test
    fun `deleting an operand record absorbs through a union-typed reference and fires when deleted over the union`() {
        val sys = system(content + """

            shape Comment as act { target: one Content? initially required, note: text }
            shape RemovePost as act { post: one Post? initially required }
            rule Remove when RemovePost { delete post }
            shape Tombstone { note: text }
            rule Mark when deleted Content { Tombstone from { note: "gone" } }
            shape Orphan = Comment where target is none
            rule Sweep when Orphan { delete this }
        """.trimIndent())
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            val post = sys.mustCommit("Post", mapOf("author" to ada, "body" to "hello"))
            val photo = sys.mustCommit("Photo", mapOf("author" to ada, "caption" to "sunset"))
            sys.mustCommit("Comment", mapOf("target" to post, "note" to "on the post"))
            val kept = sys.mustCommit("Comment", mapOf("target" to photo, "note" to "on the photo"))
            sys.mustCommit("RemovePost", mapOf("post" to post))
            assertEquals(emptyList(), sys.instancesOf("Post"))
            assertEquals(1, sys.instancesOf("Tombstone").size, "when deleted Content fired once for the post")
            assertEquals(listOf(kept), sys.instancesOf("Comment"), "the comment whose target went absent was swept")
        }
    }

    @Test
    fun `a walk through a union-typed reference ends at a record without the relationship, and until reads the record reached`() {
        val sys = system("""
            shape Alert as act { title: text }
            shape Escalation as act { source: one Trail, reason: text }
            shape Trail = Alert or Escalation
            shape Chain = Escalation {
                above: many Trail = walk source
                root: one Trail? = walk source until this is Alert
            }
        """.trimIndent())
        sys.scope {
            val alert = sys.mustCommit("Alert", mapOf("title" to "smoke"))
            val first = sys.mustCommit("Escalation", mapOf("source" to alert, "reason" to "no answer"))
            val second = sys.mustCommit("Escalation", mapOf("source" to first, "reason" to "still none"))
            assertEquals(setOf(first, alert), (sys.getAs(second, "Chain", "above") as List<*>).toSet())
            assertEquals(alert, sys.getAs(second, "Chain", "root"))
        }
        val readsAnOperandsField = """
            shape Alert as act { title: text }
            shape Escalation as act { source: one Trail, reason: text }
            shape Trail = Alert or Escalation
            shape Chain = Escalation { root: one Trail? = walk source until source is Alert }
        """.trimIndent()
        assertTrue(diags(readsAnOperandsField).any { it.code == "F1" && "'source' is declared on 'Escalation' separately" in it.message },
            "the condition is asked of an alert too: ${diags(readsAnOperandsField)}")
        run {
        }
    }

    @Test
    fun `a singular reference beside a union-typed and an operand-typed field is refused as ambiguous`() {
        val src = content + """

            shape Comment as act { target: one Content, post: one Post, note: text }
            shape Summary = Post { latest: one Comment? = (Comment for this) }
        """.trimIndent()
        val v13 = diags(src).filter { it.code == "V13" }
        assertEquals(1, v13.size, diags(src).toString())
        assertTrue("'Comment.target' and 'Comment.post'" in v13.single().message, v13.single().message)
    }

    @Test
    fun `a never over a union or a taken shape is checked after a rule creates a record of an operand`() {
        // OQ134: a constraint over a union, or over a shape several shapes take with `is`,
        // consults every operand, so a rule creating one keeps it at the transaction end
        // (checks.md V10) rather than the door, where the created record is not yet there
        val reposting = """
            shape Member as act { name: text unique }
            shape Viewed { views: integer }
            shape Post is Viewed as act { author: one Member, body: text }
            shape Photo is Viewed as act { author: one Member, caption: text }
            shape Content = Post or Photo
            shape Repost as act { original: one Post }
            rule Copy when Repost { Post from { author: original.author, body: original.body, views: original.views - 10 } }
        """.trimIndent()
        for (constraint in listOf("never (Content where views < 0)", "never (Viewed where views < 0)")) {
            val sys = system(reposting + "\n" + constraint)
            sys.scope {
                val member = sys.mustCommit("Member", mapOf("name" to "ada"))
                val post = sys.mustCommit("Post", mapOf("author" to member, "body" to "hi", "views" to 3))
                val repost = sys.commit("Repost", mapOf("original" to post))
                val refused = assertIs<CommitResult.Refused>(repost, "$constraint let a rule-created Post with views -7 land: $repost")
                assertTrue("views < 0" in refused.reason, refused.reason)
                assertEquals(1, sys.idsOf("Post").size, constraint)
            }
        }
    }

    private val borrowers = """
        shape Member as act { name: text }

        shape Library as act { name: text }

        shape Borrower = Member or Library

        shape Loan as act {
            member: one Borrower
            dueOn: Date
        }

        shape Hold as act { holder: one Borrower }

        shape HoldWithLoan = Hold where exists Loan for holder

        shape BorrowerWithLoan = Borrower where exists Loan for this
    """.trimIndent()

    @Test
    fun `the loans for this over a union find the records of the field that takes every operand`() {
        val sys = system(borrowers)
        sys.scope {
            val memberWithLoan = sys.mustCommit("Member", mapOf("name" to "ada"))
            val libraryWithLoan = sys.mustCommit("Library", mapOf("name" to "central"))
            val memberWithoutLoan = sys.mustCommit("Member", mapOf("name" to "bea"))
            val libraryWithoutLoan = sys.mustCommit("Library", mapOf("name" to "branch"))
            sys.mustCommit("Loan", mapOf("member" to memberWithLoan, "dueOn" to LocalDate.of(2026, 2, 1)))
            sys.mustCommit("Loan", mapOf("member" to libraryWithLoan, "dueOn" to LocalDate.of(2026, 2, 1)))

            assertTrue(sys.isMember(memberWithLoan, "BorrowerWithLoan"), "a member with a loan is a BorrowerWithLoan")
            assertTrue(sys.isMember(libraryWithLoan, "BorrowerWithLoan"), "a library with a loan is a BorrowerWithLoan")
            assertFalse(sys.isMember(memberWithoutLoan, "BorrowerWithLoan"), "a member with no loan is not a BorrowerWithLoan")
            assertFalse(sys.isMember(libraryWithoutLoan, "BorrowerWithLoan"), "a library with no loan is not a BorrowerWithLoan")
        }
    }

    // ── the checks that skip a cross-base refinement (gaps) ──────────────────

    @Test
    fun `V12 accepts a read of one record of a refinement over a union by the constraint that counts it`() {
        val overBase = """
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text }
            shape Comment as act { target: one Post, note: text }
            shape Popular = Post where count(comments) > 3
            shape Spotlight = Member { featured: one Post? = (Popular for this) }
        """.trimIndent()
        val overUnion = """
            shape Member as act { name: text unique }
            shape Contribution { author: one Member }
            shape Post is Contribution as act { body: text }
            shape Photo is Contribution as act { caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content, note: text }
            shape Popular = Content where count(comments) > 3
            shape Spotlight = Member { featured: one Content? = (Popular for this) }
        """.trimIndent()
        val onePopularPerMember = "\nnever (Member where count(Popular where author == this) > 1)"
        for (spec in listOf(overBase, overUnion)) {
            val refused = diags(spec).filter { it.code == "V12" }
            assertTrue(refused.size == 1 && "nothing in the spec says that one 'Member' has at most one 'Popular'" in refused.single().message, diags(spec).toString())
            assertEquals(emptyList(), diags(spec + onePopularPerMember).filter { it.code == "V12" })
        }
    }

    @Test
    fun `V24 sees a required union-typed referrer of an operand a nightly rule deletes`() {
        val deletion = "\nrule Sweep when (Post where body == \"\") on Nightly { delete this }"
        val operandTyped = content + "\nshape Comment as act { target: one Post, note: text }\n" + deletion
        assertTrue("V24" in codes(operandTyped), diags(operandTyped).toString())
        val unionTyped = content + "\nshape Comment as act { target: one Content, note: text }\n" + deletion
        assertTrue(diags(unionTyped).any { it.code == "V24" && "'Comment.target: one Content'" in it.message }, diags(unionTyped).toString())
    }

    @Test
    fun `V10 sees a nightly rule writing on an operand what a never over a union reads`() {
        val overBase = """
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text, views: integer initially 0 }
            never (Post where views < 0)
            rule Drop when (Post where views > 100) on Nightly { views = -1 }
        """.trimIndent()
        assertTrue("V10" in codes(overBase), diags(overBase).toString())
        val overUnion = """
            shape Member as act { name: text unique }
            shape Viewed { views: integer initially 0 }
            shape Post is Viewed as act { author: one Member, body: text }
            shape Photo is Viewed as act { author: one Member, caption: text }
            shape Content = Post or Photo
            never (Content where views < 0)
            rule Drop when (Post where views > 100) on Nightly { views = -1 }
        """.trimIndent()
        assertTrue(diags(overUnion).any { it.code == "V10" && "rule 'Drop' assigns" in it.message }, diags(overUnion).toString())
        // the same write by a rule an act sets off is asked nothing: the act is turned away where the transaction closes
        val setOffByARequest = overUnion.replace("rule Drop when (Post where views > 100) on Nightly { views = -1 }", "shape Unview as act { post: one Post }\nrule Drop when Unview { post.views = post.views - 1 }")
        assertTrue("V10" !in codes(setOffByARequest), diags(setOffByARequest).toString())
    }

    @Test
    fun `the predicate of a refinement or never over a union is name-checked, naming separate declarations`() {
        assertTrue(diags(content + "\nshape Odd = Content where bogus is empty").any { it.code == "F1" && "'bogus'" in it.message })
        val perOperand = """
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text, views: integer }
            shape Photo as act { author: one Member, caption: text, views: integer }
            shape Content = Post or Photo
            never (Content where views < 0)
        """.trimIndent()
        val f1 = diags(perOperand).filter { it.code == "F1" }
        assertEquals(1, f1.size, diags(perOperand).toString())
        assertTrue("'views' is declared on 'Post' and 'Photo' separately, so it is not a member of 'Content'" in f1.single().message, f1.single().message)
        assertTrue("if this is Post then this.views else" in f1.single().message && "take with 'is'" in f1.single().message, f1.single().message)
    }

    @Test
    fun `narrowing by is not, and the residual else of a three-operand or nested union, read the rest of the union`() {
        val isNot = content + "\nshape Comment as act { target: one Content, note: text }\n" +
            "shape Excerpt = Comment { label: text = if target is not Post then target.caption else target.body }"
        assertEquals(emptyList(), diags(isNot))
        val residual = """
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text }
            shape Photo as act { author: one Member, caption: text }
            shape Clip as act { author: one Member, title: text }
            shape Content = Post or Photo or Clip
            shape Comment as act { target: one Content, note: text }
            shape Excerpt = Comment { label: text = if target is Post then target.body else if target is Photo then target.caption else target.title }
        """.trimIndent()
        assertEquals(emptyList(), diags(residual))
        val nested = content + """

            shape Video as act { author: one Member, title: text }
            shape Media = Content or Video
            shape Reaction as act { about: one Media, kind: text }
            shape Labelled = Reaction { label: text = if about is Content then "c" else about.title }
        """.trimIndent()
        assertEquals(emptyList(), diags(nested))
        val stillRefused = content + "\nshape Comment as act { target: one Content, note: text }\n" +
            "shape Excerpt = Comment { label: text = if target is not Post then target.body else target.caption }"
        assertTrue(diags(stillRefused).any { it.code == "F1" && "'body' is not a member of 'Photo'" in it.message }, diags(stillRefused).toString())
    }

    @Test
    fun `narrowing inside a collection filter and on a filter's source path is licensed`() {
        val inFilter = content + "\nshape Comment as act { target: one Content, note: text }\n" +
            "shape Busy = Member { longComments: integer = count(Comment where target is Post and target.body != \"\") }"
        assertEquals(emptyList(), diags(inFilter))
        val sourcePath = """
            shape Member as act { name: text unique }
            shape Post as act { author: one Member, body: text, tags: many text }
            shape Photo as act { author: one Member, caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content, note: text }
            shape Tagged = Comment { tagCount: integer = if target is Post then length(target.body) else 0 }
        """.trimIndent()
        assertEquals(emptyList(), diags(sourcePath))
        val model = Model(Parser.parse(sourcePath))
        val tagCount = model.refinements.getValue("Tagged").members.filterIsInstance<DerivedProp>().single()
        val reads = ReadSummary().also { model.collectExpr(tagCount.expr, "Tagged", it) }
        assertTrue(!reads.opaque && ("Post" to "body") in reads.fields, "the narrowed read is carried into the summary: opaque=${reads.opaque} ${reads.fields}")
    }

    @Test
    fun `a union of refinements is read as a union of its shapes, with a view and a flag on each operand`() {
        val composite = content + """

            shape LongPost = Post where length(body) > 10
            shape Captioned = Photo where caption != ""
            shape Notable = LongPost or Captioned { tag: text = "notable" }
            shape Twice = Post or Post
            shape Mixed = Content or Post
            shape Notice { about: one Content }
            rule Note when Notable { Notice from { about: this } }
        """.trimIndent()
        assertEquals(emptyList(), diags(composite))
        val kotlin = Codegen.generate(composite, "Ex")
        assertTrue("fun twices()" in kotlin && "fun mixeds()" in kotlin, "a degenerate union still gets a view")
        assertTrue("fun notables(): List<Notable>" in kotlin, "the view of a union of refinements")
        assertTrue("val notables: NotableQuery" in kotlin, "its query")
        val view = kotlin.substringAfter("data class Notable(").substringBefore("\n}")
        assertTrue("val notices: List<Ref<Notice>>" in view, "what the operands share, the inverse of Notice.about: $view")
        assertTrue("val tag: String" in view, "its own body member: $view")
        assertTrue("author" !in view && "body" !in view && "caption" !in view, "nothing the operands declare separately or alone: $view")
        assertTrue(") : Ref<Keyed>" in view, "a reference to a record of any of its shapes: $view")
        val post = kotlin.substringAfter("data class Post(").substringBefore("\n}")
        val photo = kotlin.substringAfter("data class Photo(").substringBefore("\n}")
        assertTrue("val isNotable: Boolean" in post && "val isNotable: Boolean" in photo, "a membership flag on each operand")
        assertTrue("val isLongPost: Boolean" in post && "isLongPost" !in photo, "an operand's own refinement flags that operand only")
        val sys = system(composite)
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            val long = sys.mustCommit("Post", mapOf("author" to ada, "body" to "a post long enough to be notable"))
            sys.mustCommit("Post", mapOf("author" to ada, "body" to "short"))
            val captioned = sys.mustCommit("Photo", mapOf("author" to ada, "caption" to "dawn"))
            sys.mustCommit("Photo", mapOf("author" to ada, "caption" to ""))
            assertEquals(setOf(long, captioned), sys.instancesOf("Notable").toSet())
            assertEquals(setOf(long, captioned), sys.instancesOf("Notice").map { sys.get(it, "about") }.toSet())
        }
    }

    @Test
    fun `the element of a refinement-filtered collection is the refinement, so its body properties can be summed`() {
        val sys = system("""
            shape Member as act { name: text unique }
            shape Claim as act { member: one Member, amount: integer, paid: boolean }
            shape PaidClaim = Claim where paid { patientPays: integer = amount / 2 }
            shape Account = Member { owed: integer = sum(claims where PaidClaim, patientPays) }
        """.trimIndent())
        sys.scope {
            val ada = sys.mustCommit("Member", mapOf("name" to "Ada"))
            sys.mustCommit("Claim", mapOf("member" to ada, "amount" to 10, "paid" to true))
            sys.mustCommit("Claim", mapOf("member" to ada, "amount" to 30, "paid" to true))
            sys.mustCommit("Claim", mapOf("member" to ada, "amount" to 100, "paid" to false))
            assertEquals(java.math.BigDecimal(20), sys.getAs(ada, "Account", "owed"))
        }
    }

    @Test
    fun `the diagrams draw a static union and a refinement over it`() {
        val gallery = java.io.File("../examples/gallery/gallery.velle").readText()
        val doc = DiagramGen.generate(gallery, "Gallery")
        assertTrue("class Contribution {" in doc, "a shape other shapes take has a box")
        val classDiagram = doc.substringBefore("## State flow")
        assertTrue("class Content {" in classDiagram && "<<union>>" in classDiagram, classDiagram)
        assertTrue("Content <|-- Post : or" in classDiagram && "Content <|-- Photo : or" in classDiagram, classDiagram)
        assertTrue("class Popular {" in classDiagram && "Content <|-- Popular" in classDiagram, classDiagram)
        val stateFlow = doc.substringAfter("## State flow")
        assertTrue("### Post" in stateFlow && "### Photo" in stateFlow && "**Popular**" in stateFlow, stateFlow)
    }

    @Test
    fun `creating a union is refused naming its operands`() {
        val src = content + "\nshape Flag as act { about: one Content }\nrule Make when Flag { Content from { author: about.author } }"
        assertTrue(diags(src).any { "creates 'Content', which has no records of its own: a record of it is a Post or a Photo; create one of them" in it.message }, diags(src).toString())
    }

    @Test
    fun `a narrowed read of an operand's own scalar field is keyed on its path and widens nothing`() {
        // OQ134: `target.body` under `target is Post` reads Post.body at the comment's
        // target, a queue key; a scalar read ends the path without being unresolved (A5)
        val source = """
            shape Member as act { name: text unique }
            shape Authored { author: one Member }
            shape Post is Authored as act { body: text }
            shape Photo is Authored as act { caption: text }
            shape Content = Post or Photo
            shape Comment as act { author: one Member, target: one Content }
            shape CommentNotice { recipient: one Member, comment: one Comment, excerpt: text }
            rule NotifyAuthor when Comment {
                CommentNotice from {
                    recipient: target.author
                    comment: this
                    excerpt: if target is Post then target.body else target.caption
                }
            }
        """.trimIndent()
        assertEquals(emptyList(), diags(source))
        val advisories = Validator.advisories(source)
        assertTrue(advisories.none { it.code == "A5" }, advisories.toString())
        assertEquals(emptyMap(), DomainAnalysis(Model(Parser.parse(source))).commitWidenings())
    }

    @Test
    fun `a never over a union or a taken shape shows a step present on each operand`() {
        // OQ140: the constraint is enforced on every operand (OQ134), so V11 spends it in a
        // scope over any of them; a rule assigning the step on either operand unspends it
        val credited = """
            shape Member as act { name: text unique }
            shape Attributed { source: one Member?, sourceLabel: text? }
            shape Post is Attributed as act { body: text, credit: text = if sourceLabel is some then source.name else "" }
            shape Photo is Attributed as act { caption: text }
            shape Content = Post or Photo
        """.trimIndent()
        fun refusesTheRead(rest: String) =
            diags(credited + "\n" + rest).any { it.code == "V11" && "'source.name' reads through 'source'" in it.message }
        assertTrue(!refusesTheRead("never (Content where sourceLabel is some and source is none)"))
        assertTrue(!refusesTheRead("never (Attributed where sourceLabel is some and source is none)"))
        assertTrue(!refusesTheRead("never (Post where sourceLabel is some and source is none)"))
        assertTrue(refusesTheRead("never (Content where source is none)\nshape Credited = Content where sourceLabel is some".replace("never (Content", "never (Credited")),
            "a constraint over a refinement of the union licenses nothing in the bare operand's scope")
        assertTrue(refusesTheRead("""
            never (Content where sourceLabel is some and source is none)
            shape Disown as act { photo: one Photo }
            rule Forget when Disown { photo.source = none }
        """.trimIndent()), "a rule assigning the step on the other operand unspends the constraint")
    }
}
