package velle.shapes

import velle.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/** The words that say what is stored (Reference §4): `shape`, `shape ... as act`, `act`, and `transient shape`. */
class StoredAndUnstoredSpellingsTest {

    private val customer = "shape Customer as act { name: text }\n"

    private fun messages(source: String): List<String> = Validator.validate(source).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun syntaxError(source: String): String = assertFailsWith<VelleSyntaxError> { Parser.parse(source) }.message!!

    private fun quotes(actHeader: String, itemHeader: String) = customer + """
        $actHeader QuoteHeader { customer: one Customer } with quoteLines
        $itemHeader QuoteLine { quoteHeader: one QuoteHeader, sku: text }
        shape Quote { customer: one Customer }
        rule Answer when QuoteHeader { Quote from { customer: customer } }
    """.trimIndent()

    @Test
    fun `an act leaves no record, and a shape that is an act leaves one`() {
        val source = customer + "act Rename { customer: one Customer, newName: text }\nrule ApplyRename when Rename { customer.name = newName }"
        assertEquals(emptyList(), messages(source))
        val system = VelleSystem(Model(Parser.parse(source)))
        system.scope {
            val ada = assertIs<CommitResult.Accepted>(system.commit("Customer", mapOf("name" to "Ada"))).id
            assertIs<CommitResult.Accepted>(system.commit("Rename", mapOf("customer" to ada, "newName" to "Ada Lovelace")))
            assertEquals("Ada Lovelace", system.get(ada, "name"))
            assertEquals(listOf(ada), system.instancesOf("Customer"))
            assertEquals(emptyList(), system.instancesOf("Rename"))
        }
    }

    @Test
    fun `an act that nothing answers is refused, so an old stored act does not change its meaning unseen`() {
        assertContains(messages("act Customer { name: text }").single(), "[V18]")
        assertEquals(emptyList(), messages(customer))
    }

    @Test
    fun `a stored act keeps the words is, by, and with in one order`() {
        val source = """
            shape Dated { onDay: Date }
            act Hire { name: text }
            shape Staff { name: text }
            rule AddStaff when Hire { Staff from { name: name } }
            shape Visit is Dated as act by Staff as visitor { place: text } with visitNotes
            shape VisitNote { visit: one Visit, note: text }
            visible to anyone
        """.trimIndent()
        assertEquals(emptyList(), messages(source))
        val visit = Parser.parse(source).filterIsInstance<ShapeDecl>().single { shape -> shape.name == "Visit" }
        assertContains(Printer.print(visit), "shape Visit is Dated as act by Staff as visitor {")
    }

    @Test
    fun `what is printed reads back as the same declaration`() {
        val sources = listOf("act A { a: text }", "shape A as act { a: text }", "shape A { a: text }", "transient shape A { a: text }")
        for (source in sources) {
            val declaration = Parser.parse(source).single()
            assertEquals(declaration, Parser.parse(Printer.print(declaration)).single(), source)
        }
    }

    @Test
    fun `transient is refused before an act, a shape that is an act, and a refinement`() {
        assertContains(syntaxError("transient act SignUp { name: text }"), "an act is never stored, so 'transient' is not written before it: write 'act'")
        assertContains(syntaxError("transient shape SignUp as act { name: text }"), "write 'act SignUp'")
        assertContains(syntaxError("transient shape Short = SignUp where name == \"\""), "a refinement has no records of its own")
    }

    @Test
    fun `only an act has an actor`() {
        assertContains(syntaxError("shape Order by Staff { total: integer }"), "write 'shape Order as act by ...'")
    }

    @Test
    fun `a part says whether it is stored, and is stored when its act is`() {
        assertEquals(emptyList(), messages(quotes("act", "transient shape")))
        assertEquals(listOf("[V22] 'QuoteLine' arrives with the act 'QuoteHeader', which is never stored, and so is not stored either. Declare it 'transient shape QuoteLine'"),
            messages(quotes("act", "shape")))
        val stored = customer + "shape Order as act { customer: one Customer } with orderLines\n"
        assertEquals(emptyList(), messages(stored + "shape OrderLine { order: one Order }"))
        assertContains(messages(stored + "transient shape OrderLine { order: one Order }").toString(), "Declare it 'shape OrderLine'")
    }

    @Test
    fun `a transient shape that no act carries is refused`() {
        assertContains(messages(customer + "transient shape Note { words: text }").single(), "[V17] no act carries 'Note'")
    }
}
