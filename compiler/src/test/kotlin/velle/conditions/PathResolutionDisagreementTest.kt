package velle.conditions

import velle.*
import java.time.Instant
import java.time.LocalDate
import velle.validation.conditionReadsRefTo
import velle.validation.readsReferenceTo
import velle.validation.refinementPolarities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Places where two parts of the compiler disagree about what one path in a spec means, pinned
 * before every path was resolved once into one model (`velle.spec`). Each test asserts what the compiler does
 * today and says in its comment which parts disagree and what the other part answers, so the
 * test is flipped when the parts are made to agree. Every one has been flipped.
 */
class PathResolutionDisagreementTest {

    private fun accepted(result: CommitResult): Long {
        assertIs<CommitResult.Accepted>(result, "commit refused: $result")
        return result.id
    }

    // ── 1. narrowing kept under `this.target` by the validator, under `target` by the model ──

    private fun gallery(excerpt: String) = """
        shape Post as act { body: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Comment as act {
            target: one Content
            excerpt: text = $excerpt
        }
    """.trimIndent()

    private fun excerptTypeByTheModel(spec: String): VType? {
        val model = Model(Parser.parse(spec))
        val excerpt = model.membersOf("Comment").getValue("excerpt").derived!!.expr
        return model.types.of(excerpt, "Comment")
    }

    @Test
    fun `a test spelled with this narrows a read spelled without it, for the validator as for the model's typing`() {
        val sameSpelling = gallery("if this.target is Post then this.target.body else \"\"")
        val mixedSpelling = gallery("if this.target is Post then target.body else \"\"")

        // at the top of a condition `this.target` and `target` name one path, so the read of 'body' is on a Post
        assertEquals(emptyList(), Validator.validate(sameSpelling))
        assertEquals(emptyList(), Validator.validate(mixedSpelling))
        assertEquals(VType.Text, excerptTypeByTheModel(mixedSpelling))
    }

    @Test
    fun `a test spelled without this narrows a read spelled with it, for the validator as for the model's typing`() {
        val mixedSpelling = gallery("if target is Post then this.target.body else \"\"")

        assertEquals(emptyList(), Validator.validate(mixedSpelling))
        assertEquals(VType.Text, excerptTypeByTheModel(mixedSpelling))
    }

    @Test
    fun `the polarity walk reads this inside a filter as the subject, as the read summary does`() {
        val spec = """
            shape Member as act {
                name: text
                flagged: boolean = count(warnings) > 0   -- Member's 'flagged' counts Warnings
            }
            shape Warning as act { member: one Member }
            shape Loan as act {
                member: one Member
                flagged: boolean = count(holds) > 0      -- Loan's 'flagged' counts Holds
            }
            shape Hold as act { loan: one Loan }
            -- inside the filter over loans, 'this' is still the member (Reference §10)
            shape Watched = Member where exists (loans where this.flagged)
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))
        val model = Model(Parser.parse(spec))

        // Model.collectExpr keeps 'this' as the subject: the refinement reads Member.flagged, so Warnings
        val summary = model.predicateSummary("Watched")
        assertTrue(("Warning" to "member") in summary.fields, "read summary: ${summary.fields}")
        assertFalse(summary.fields.any { (shape, _) -> shape == "Hold" }, "read summary: ${summary.fields}")

        // the polarity walk resolves 'this.flagged' on the subject too, so the signs name Warnings, not Holds
        val polarities = Validator(model).refinementPolarities("Watched")
        assertEquals(mapOf("Loan" to 1, "Warning" to 0), polarities.signByConsult)
        assertTrue(polarities.complete)
    }

    // ── 3. a bare name inside a nested filter: the subject for ExprTypes, the element elsewhere ──

    @Test
    fun `a bare collection inside a filter over another shape is typed on the element, as the model reads it, so the validator accepts the sum`() {
        val spec = """
            shape Customer as act {
                name: text
                lines: many Remark                       -- the customer's own 'lines' hold Remarks
                bigOrders: integer = count(orders where sum(lines, amount) > 100)
            }
            shape Remark as act { amount: text }
            shape Order as act { customer: one Customer }         -- an order's inferred 'lines' hold Lines
            shape Line as act { order: one Order, amount: decimal }
        """.trimIndent()

        // inside the filter over orders a bare 'lines' is the order's Lines, and 'amount' a decimal
        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(VType.Num("decimal"), Model(Parser.parse(spec)).types.of(Parser.parsePredicate("sum(lines, amount)"), "Order", TypeEnv(thisScope = "Customer")))

        // Model.collectionElement resolves the bare 'lines' on the innermost element, the Order
        val model = Model(Parser.parse(spec))
        assertEquals("Line", model.collectionElement(CollectionExpr(listOf(Binding(PathExpr("lines")))), "Order"))
    }

    @Test
    fun `a walk inside a filter over another shape is typed on the element by ExprTypes, as the model finds it`() {
        val spec = """
            shape Customer as act { name: text }
            shape Order as act { customer: one Customer, parent: one Order? }
            shape Deep = Customer where exists (orders where (walk parent until parent is none) is some)
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))
        val model = Model(Parser.parse(spec))

        // both follow 'parent' on the element, the Order, not on the subject, the Customer
        assertEquals(VType.Coll("Order"), model.types.of(WalkExpr("parent"), "Order", TypeEnv(thisScope = "Customer")))
        assertEquals(VType.Coll("Order"), model.walkType(WalkExpr("parent"), "Order"))
    }

    // ── 4. a filter over two collections: the first for the transient check, the last elsewhere ──

    private fun accounts(bindings: String) = """
        shape Account as act { name: text }
        shape Payment as act { account: one Account, amount: decimal }
        shape Charge as act { account: one Account, transient amount: decimal }   -- Charge's 'amount' is input only
        shape Matched = Account where exists ($bindings where amount > 5)
    """.trimIndent()

    @Test
    fun `the transient check reads a bare name in a filter over two collections on the last, so it accepts a read of its stored field`() {
        val spec = accounts("charges as charge, payments")

        // the bare 'amount' is the last binding's, Payment's, which is stored
        assertEquals(emptyList(), Validator.validate(spec))
        assertTrue(("Payment" to "amount") in Model(Parser.parse(spec)).predicateSummary("Matched").fields)
    }

    @Test
    fun `the transient check reads a bare name in a filter over two collections on the last, so it refuses a read of its transient field`() {
        val spec = accounts("payments as payment, charges")

        // the bare 'amount' is Charge's, which is in the act's input and not in its record
        assertEquals(listOf("V37"), Validator.validate(spec).map { diagnostic -> diagnostic.code })
        assertTrue(("Charge" to "amount") in Model(Parser.parse(spec)).predicateSummary("Matched").fields)
    }

    // ── 5. a write to a field taken with `is`: the taken shape for Domains, each taker for Model ──

    private fun reassignments(postDeclaration: String) = """
        shape Member as act { name: text, credits: integer initially 0 }
        $postDeclaration
        act Reassign { post: one Post, receiver: one Member }
        rule Move when Reassign { post.author = receiver }
        -- wakes when a post's author changes, and writes the author's credits
        rule Credit when (Post where author.name == "Ada") on commit { author.credits = author.credits + 1 }
    """.trimIndent()

    private fun reassignKeys(spec: String): List<String> {
        assertEquals(emptyList(), Validator.validate(spec))
        return DomainAnalysis(Model(Parser.parse(spec))).actDomains.getValue("Reassign").renderKeys("reassign").sorted()
    }

    @Test
    fun `a read of a field declared on a taken shape widens over the taker read, not over every taker`() {
        val spec = """
            shape Peptide as act { name: text, noted: boolean initially false }
            shape Trial { peptide: one Peptide }         -- GreenhouseTrial and FieldTrial take 'peptide'
            shape GreenhouseTrial is Trial as act { bench: text }
            shape FieldTrial is Trial as act { site: text }
            -- reads 'peptide' on GreenhouseTrials only, with no key back to the act
            rule Note when (Peptide where not noted and exists (GreenhouseTrial where peptide.name == "p1")) on commit { noted = true }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        // the read lands on GreenhouseTrial's records (Model.recordsHolding), as the read analysis records it
        val widened = DomainAnalysis(Model(Parser.parse(spec))).actDomains.values.flatMap { domain -> domain.widenings }.map { widening -> widening.shape }.toSet()
        assertTrue("FieldTrial" !in widened, widened.toString())
    }

    @Test
    fun `a write to a field declared on a taken shape wakes the rule it wakes when the field is declared on the act`() {
        val declaredOnPost = reassignments("shape Post as act { title: text, author: one Member }")
        val takenFromContribution = reassignments("shape Contribution { author: one Member }\nshape Post is Contribution as act { title: text }")

        // the write lands on Post's records either way (Model.recordsHolding), so Credit is woken
        // and the author it writes is keyed
        assertEquals(listOf("reassign.post", "reassign.post.author", "reassign.receiver"), reassignKeys(declaredOnPost))
        assertEquals(listOf("reassign.post", "reassign.post.author", "reassign.receiver"), reassignKeys(takenFromContribution))
    }

    // ── 6. a refinement named inside a watcher's `where`: not followed for correlations ──

    private fun finedNotices(condition: String) = """
        shape Member as act { name: text }
        shape Fine as act { member: one Member }
        shape Fined = Member where exists Fine for this
        shape FinedNotice { member: one Member }
        rule NoticeFined when $condition on commit { FinedNotice from { member: this } }
    """.trimIndent()

    private fun fineDomain(condition: String): SerializationDomain {
        val spec = finedNotices(condition)
        assertEquals(emptyList(), Validator.validate(spec))
        return DomainAnalysis(Model(Parser.parse(spec))).actDomains.getValue("Fine")
    }

    @Test
    fun `a refinement named inside a rule's where is followed for the subject's correlations, as the same refinement as the condition's shape is`() {
        val asTheShape = fineDomain("(Fined where name != \"\")")
        assertEquals(listOf("fine.member"), asTheShape.renderKeys("fine"))
        assertFalse(asTheShape.wide, "widenings: ${asTheShape.widenings}")

        // a bare 'Fined' and 'this is Fined' test the subject against the refinement, so the route
        // from a Fine back to its member is followed and the domain does not widen
        for (condition in listOf("(Member where Fined and name != \"\")", "(Member where this is Fined and name != \"\")")) {
            val insideTheWhere = fineDomain(condition)
            assertFalse(insideTheWhere.widenings.any { widening -> widening.shape == "Fine" }, "$condition widenings: ${insideTheWhere.widenings}")
        }
    }

    // ── 7. a `for each` name as a path root: an unknown step for Domains' body routes ──

    private fun annotations(scan: String) = """
        shape Branch as act { name: text }
        shape Account as act {
            branch: one Branch
            risky: boolean = exists (Transfer where source == this)   -- correlates Transfers on 'source'
        }
        -- two references to Account, so no inverse is inferred onto it
        shape Transfer as act { source: one Account, target: one Account, note: text initially "" }
        shape Report { account: one Account, risky: boolean }
        act Annotate { transfer: one Transfer, note: text }
        rule Note when Annotate { transfer.note = note }
        $scan
    """.trimIndent()

    private fun annotateKeys(scan: String): List<String> {
        val spec = annotations(scan)
        assertEquals(emptyList(), Validator.validate(spec))
        return DomainAnalysis(Model(Parser.parse(spec))).actDomains.getValue("Annotate").renderKeys("annotate").sorted()
    }

    @Test
    fun `a read through a for each name gives the serialization domain the correlation route the same read through the subject does`() {
        val throughTheSubject = "rule Scan when Account on commit { Report from { account: this, risky: risky } }"
        val throughALoopName = "rule Scan when Branch on commit { for each account in accounts { Report from { account: account, risky: account.risky } } }"

        // a body reading 'risky' correlates Transfers on 'source', so a write to a Transfer keys its source
        assertEquals(listOf("annotate.transfer", "annotate.transfer.source"), annotateKeys(throughTheSubject))
        // the loop name 'account' starts the path at its element, an Account (Model.namesBoundIn)
        assertEquals(listOf("annotate.transfer", "annotate.transfer.source"), annotateKeys(throughALoopName))
    }

    // ── 8. a union-typed reference: no store pre-filter for Query, a match for the Evaluator ──

    private val comments = """
        shape Post as act { body: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Comment as act { target: one Content }
        shape Discussed = Post where exists Comment for this
        shape DiscussedByFilter = Post where exists (Comment where target == this)
    """.trimIndent()

    private fun preFilter(spec: String, refinement: String): QF =
        QueryCompiler(Model(Parser.parse(spec)), LocalDate.of(2026, 1, 1), Instant.parse("2026-01-01T00:00:00Z")).filterFor(RefName(refinement))

    @Test
    fun `exists for this over a union-typed reference compiles to the store pre-filter a plain reference does, as the Evaluator matches it`() {
        assertEquals(emptyList(), Validator.validate(comments))
        val plainReference = comments.replace("target: one Content", "target: one Post")
        assertEquals(QF.Exists("Comment", "target", QF.True), preFilter(plainReference, "Discussed"))
        assertEquals(QF.Exists("Comment", "target", QF.True), preFilter(plainReference, "DiscussedByFilter"))

        // a reference typed Content holds Posts (Model.referencesRecordsOf), so both forms correlate on 'target'
        assertEquals(QF.Exists("Comment", "target", QF.True), preFilter(comments, "Discussed"))
        assertEquals(QF.Exists("Comment", "target", QF.True), preFilter(comments, "DiscussedByFilter"))

        // the Evaluator matches the reference by the bases of its declared type
        val system = VelleSystem(Model(Parser.parse(comments)))
        system.scope {
            val post = accepted(system.commit("Post", mapOf("body" to "hello")))
            accepted(system.commit("Comment", mapOf("target" to post)))
            assertTrue(system.isMember(post, "Discussed"))
            assertTrue(system.isMember(post, "DiscussedByFilter"))
        }
    }

    // ── 9. a union-typed reference: no read through it for ReadConflicts, a read for PossibleCommits ──

    @Test
    fun `a read of a union-typed reference is a read of a reference to its operand, for the read conflicts as for the possible commits`() {
        val spec = """
            shape Post as act { body: text }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content, body: text }
            shape Note { comment: one Comment }
            rule Noted when (Comment where target.id != none) { Note from { comment: this } }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))
        val model = Model(Parser.parse(spec))
        val validator = Validator(model)
        val rule = model.rules.getValue("Noted")
        val conditionReads = model.summaryOfRefExpr(rule.condition)
        assertEquals(setOf("Comment" to "target"), conditionReads.fields.toSet())

        // both ask whether a field typed Content holds Posts (Model.referencesRecordsOf)
        assertTrue(validator.readsReferenceTo(conditionReads, "Post"))
        assertTrue(validator.conditionReadsRefTo(rule, "Post"))
    }

    // ── 12. the right side of an `or`: narrowed for the validator, not for the read analysis ──

    @Test
    fun `the right side of an or is read where its left side failed, for the read analysis as for the validator`() {
        val spec = """
            shape Post as act { body: text }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content }
            shape PhotoOrEmptyPost = Comment where target is Photo or target.body == ""
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        // where 'target is Photo' failed the target is a Post, so 'body' is read on Post
        val reads = Model(Parser.parse(spec)).predicateSummary("PhotoOrEmptyPost")
        assertFalse(reads.opaque)
        assertTrue(("Post" to "body") in reads.fields)
    }

    // ── 13. a filter that names a refinement: its members for the validator, the collection's for the read analysis ──

    @Test
    fun `a filter that names a refinement reads that refinement's own properties, for the read analysis as for the validator`() {
        val spec = """
            shape Member as act { name: text }
            shape Loan as act {
                member: one Member
                fee: integer
            }
            shape LateLoan = Loan where fee > 0 {
                penalty: integer = fee * 2
            }
            shape PenalisedMember = Member where exists (loans where LateLoan and penalty > 10)
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        // 'penalty' is a property of LateLoan, which the filter names, and it reads 'fee'
        val reads = Model(Parser.parse(spec)).predicateSummary("PenalisedMember")
        assertFalse(reads.opaque)
        assertTrue(("Loan" to "fee") in reads.fields)
    }

    // ── 14. a walk's `until`: a name the filter around it binds resolves for the validator, not for the read analysis ──

    private val renewals = """
        shape Member as act { name: text }
        shape Loan as act {
            member: one Member
            title: text
            renewedFrom: one Loan?
        }
    """.trimIndent()

    @Test
    fun `a walk's until reads a name the filter around it binds, for the read analysis as for the validator`() {
        val spec = renewals + "\nshape Renewer = Member where exists (loans as loan where (walk renewedFrom until title == loan.member.name) is some)"
        assertEquals(emptyList(), Validator.validate(spec))

        val reads = Model(Parser.parse(spec)).predicateSummary("Renewer")
        assertFalse(reads.opaque)
        assertTrue(("Member" to "name") in reads.fields)
    }

    // ── 15. a walk's `until`: the record reached for the running system, the outer subject for the validator ──

    @Test
    fun `this in a walk's until inside a filter names the record reached, for the validator as for the running system`() {
        val readsTheLoan = renewals + "\nshape Renewer = Member where exists (loans where (walk renewedFrom until this.title == \"first\") is some)"
        val readsTheMember = renewals + "\nshape Renewer = Member where exists (loans where (walk renewedFrom until this.name == \"first\") is some)"

        assertEquals(emptyList(), Validator.validate(readsTheLoan))
        assertEquals(listOf("'name' is not a member of 'Loan'"), Validator.validate(readsTheMember).map { diagnostic -> diagnostic.message })

        val system = VelleSystem(Model(Parser.parse(readsTheLoan)))
        system.scope {
            val member = accepted(system.commit("Member", mapOf("name" to "first")))
            val first = accepted(system.commit("Loan", mapOf("member" to member, "title" to "first")))
            accepted(system.commit("Loan", mapOf("member" to member, "title" to "second", "renewedFrom" to first)))
            assertTrue(system.isMember(member, "Renewer"))
        }
    }

    // ── 16. the transient check: no narrowing, no `for each` name in a later source, another record of the act taken for the act ──

    private val charges = """
        shape Account as act { name: text }
        shape Refund as act { account: one Account, amount: decimal }
        shape Charge as act { account: one Account, transient amount: decimal }   -- Charge's 'amount' is input only
        shape Movement = Refund or Charge
    """.trimIndent()

    private fun codes(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.code }

    @Test
    fun `the transient check reads a path after an is test on the shape the test shows, as the validator resolves it`() {
        val spec = charges + """

            shape Dispute as act {
                about: one Movement
                large: boolean = if about is Charge then about.amount > 5 else false
            }
        """.trimIndent()

        // where 'about is Charge' holds, 'about.amount' is Charge's transient field
        assertEquals(listOf("V37"), codes(spec))
    }

    @Test
    fun `the transient check reads a for each source on the names before it`() {
        val spec = charges + """

            shape Review as act { account: one Account }
            shape Line { review: one Review, size: integer }
            rule Lines when Review {
                for each charge in account.charges, size from 1 to charge.amount {
                    Line from { review: this, size: size }
                }
            }
        """.trimIndent()

        // 'charge' is a Charge by the time the second source is read, so 'charge.amount' is its transient field
        assertTrue("V37" in codes(spec), "expected V37 among ${codes(spec)}")
    }

    @Test
    fun `the transient check takes a bare name inside a filter over the act's own shape as another record's field`() {
        val spec = charges + "\nnever (Charge where exists (Charge where amount > 5))"

        // inside the filter 'amount' is read on every Charge on the books, none of which has it in its record
        assertEquals(listOf("V37"), codes(spec))
    }

    // ── 17. the polarity walk: no `is` test, so a read the test licenses is not followed ──

    @Test
    fun `the polarity walk reads a path after an is test on the shape the test shows, as the read summary does`() {
        val spec = """
            shape Post as act {
                body: text
                answered: boolean = count(answers) > 0   -- reads Answers
            }
            shape Answer as act { post: one Post }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Comment as act { target: one Content }
            shape OnAnsweredPost = Comment where target is Post and target.answered
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))
        val model = Model(Parser.parse(spec))

        // 'target.answered' is Post's property where 'target is Post' holds, so the walk follows it to Answer
        val polarities = Validator(model).refinementPolarities("OnAnsweredPost")
        assertTrue(polarities.complete)
        assertEquals(0, polarities.signByConsult["Answer"])
    }

    // ── 18. a filter that names a refinement: the collection's shape for Domains, the refinement elsewhere ──

    @Test
    fun `the serialization domain reads a filter that names a refinement on that refinement's own properties, as the validator does`() {
        val spec = """
            shape Member as act { name: text, flagged: boolean initially false }
            shape Loan as act { member: one Member, fee: integer }
            shape LateLoan = Loan where fee > 0 {
                penalty: integer = fee * 2
            }
            rule Flag when (Member where not flagged and exists (loans where LateLoan and penalty > 10)) on commit { flagged = true }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        // 'penalty' is LateLoan's property, read on the member's own loans, so no read is left unattributed
        val widenings = DomainAnalysis(Model(Parser.parse(spec))).actDomains.values.flatMap { domain -> domain.widenings }
        assertEquals(emptyList(), widenings.map { widening -> widening.toString() })
    }

    // ── 20. a second binding's source: the first binding's record for Domains, the enclosing record elsewhere ──

    @Test
    fun `the serialization domain reads each source of a collection on the record the collection is written on, as the running system does`() {
        val spec = """
            shape Ingredient as act { name: text }
            shape Drug as act { name: text, ingredients: many Ingredient }
            shape Patient as act { name: text, allergies: many Ingredient }
            shape Prescription as act { drug: one Drug, patient: one Patient, flagged: boolean initially false }
            rule Flag when (Prescription where not flagged and exists (drug.ingredients as ingredient, patient.allergies as allergy where ingredient == allergy)) on commit { flagged = true }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        // 'patient' is the prescription's field; read on an Ingredient it resolved to nothing
        val widenings = DomainAnalysis(Model(Parser.parse(spec))).actDomains.values.flatMap { domain -> domain.widenings }
        assertEquals(emptyList(), widenings.map { widening -> widening.toString() }.filter { reason -> "cannot be resolved" in reason })
    }

    // ── 21. this inside a filter, and an is test on a reference: both read by the serialization domain ──

    @Test
    fun `the serialization domain reads a field of this inside a filter on the subject`() {
        val spec = """
            shape Branch as act { name: text }
            shape Member as act { name: text, branch: one Branch, flagged: boolean initially false }
            shape Loan as act { member: one Member, branch: one Branch }
            rule Flag when (Member where not flagged and exists (loans where branch == this.branch)) on commit { flagged = true }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        val widenings = DomainAnalysis(Model(Parser.parse(spec))).actDomains.values.flatMap { domain -> domain.widenings }
        assertEquals(emptyList(), widenings.map { widening -> widening.toString() })
    }

    @Test
    fun `the serialization domain follows an is test on a reference into the refinement it names`() {
        val spec = """
            shape Member as act { name: text }
            shape Loan as act { member: one Member, fee: integer }
            shape LateLoan = Loan where fee > 0
            shape Notice as act { loan: one Loan, sent: boolean initially false }
            rule Send when (Notice where not sent and loan is LateLoan) on commit { sent = true }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec))

        val widenings = DomainAnalysis(Model(Parser.parse(spec))).actDomains.values.flatMap { domain -> domain.widenings }
        assertEquals(emptyList(), widenings.map { widening -> widening.toString() })
    }

    // ── 19. a test on the subject, read by the validator as a test on a filter's record ──

    @Test
    fun `a test on the subject does not hold for a field of the same name on a filter's record`() {
        val shapes = """
            shape Post as act { body: text }
            shape Photo as act { caption: text }
            shape Content = Post or Photo
            shape Thread as act { target: one Content }
            shape Comment as act { target: one Content, thread: one Thread }
        """.trimIndent()

        // inside the filter `target` is the comment's field, which the test on the thread's did not narrow
        val testedOnThread = "shape ThreadWithEmptyComment = Thread where target is Post and exists (comments where target.body == \"\")"
        assertEquals(listOf("F1"), Validator.validate(shapes + "\n" + testedOnThread).map { diagnostic -> diagnostic.code })

        // tested on the comment, the read is of a Post, and a comment about a photo is passed over
        val testedOnComment = "shape ThreadWithEmptyComment = Thread where exists (comments where target is Post and target.body == \"\")"
        val spec = shapes + "\n" + testedOnComment
        assertEquals(emptyList(), Validator.validate(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val emptyPost = accepted(system.commit("Post", mapOf("body" to "")))
            val photo = accepted(system.commit("Photo", mapOf("caption" to "sunset")))
            val thread = accepted(system.commit("Thread", mapOf("target" to emptyPost)))
            accepted(system.commit("Comment", mapOf("target" to photo, "thread" to thread)))
            assertEquals(false, system.isMember(thread, "ThreadWithEmptyComment"))
            accepted(system.commit("Comment", mapOf("target" to emptyPost, "thread" to thread)))
            assertEquals(true, system.isMember(thread, "ThreadWithEmptyComment"))
        }
    }
}
