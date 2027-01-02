package velle.generated.batches

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.CommitResult
import velle.Model
import velle.Parser
import velle.Validator
import velle.VelleRuntimeError
import velle.VelleSystem

/**
 * The findings of the batches pass (OQ16's calibration record, B1–B6), each
 * pinned as a probe over a small spec so the record points at something that
 * runs. B2 is retired: the probe now shows the construct that closed it. Every probe asserts what the compiler and runtime do *today*; where
 * the Reference says otherwise, the comment says so and names the work item.
 * A probe that starts failing is a finding that moved.
 */
class BatchesProbesTest {

    private fun codes(src: String) = Validator.validate(src).map { it.code }
    private fun messages(src: String) = Validator.validate(src).joinToString("\n") { "[${it.code}] ${it.message}" }
    private fun system(src: String) = VelleSystem(Model(Parser.parse(src)))
    private fun VelleSystem.accept(shape: String, vararg fields: Pair<String, Any?>, parts: Map<String, List<Map<String, Any?>>> = emptyMap()): Long =
        commit(shape, fields.toMap(), parts).let { assertIs<CommitResult.Accepted>(it, "refused: $it").id }

    /** The spelling the example settled on, minus what each probe varies. */
    private val inverted = """
        shape Peptide as act { code: text }
        shape Strain as act { name: text }
        shape Fermentation as act { strain: one Strain }
        shape ExternalOrder as act { orderItem: text }
        shape Composition as act { mixedOn: Date } with components
        shape Component {
            composition: one Composition
            source: one PeptideBatch
            amountMg: decimal
        }
        shape Origin = Fermentation or ExternalOrder or Composition
        shape PeptideBatch as act {
            peptide: one Peptide
            quantityMg: decimal
            origin: one Origin
        }
    """.trimIndent()

    // ── B1: the direct translation — a field declared three times is not shared by the union ──

    private val direct = """
        shape Peptide as act { code: text }
        shape Fermented as act { peptide: one Peptide, quantityMg: decimal, strain: text }
        shape Ordered as act   { peptide: one Peptide, quantityMg: decimal, vendor: text }
        shape Composite as act { peptide: one Peptide, quantityMg: decimal }
        shape PeptideBatch = Fermented or Ordered or Composite
    """.trimIndent()

    @Test
    fun `B1 - a never over the union reading a field declared three times is refused naming the declarations`() {
        // Reference §9: three declarations that happen to agree are not shared,
        // so a constraint over the union cannot read the field. The message
        // names the declarations and the two spellings: narrowing, or one
        // declaration on a shape the three take with `is`.
        val src = direct + "\nnever (PeptideBatch where quantityMg <= 0)"
        val f1 = Validator.validate(src).filter { it.code == "F1" }
        assertEquals(1, f1.size, messages(src))
        assertTrue("'quantityMg' is declared on 'Fermented' and 'Ordered' and 'Composite' separately" in f1.single().message, f1.single().message)
        assertTrue("take with 'is'" in f1.single().message, f1.single().message)
    }

    @Test
    fun `B1 - the same read in a rule body is refused, and so is a nonsense name in a union predicate`() {
        val body = direct + """

            shape Label { batch: one PeptideBatch, mg: decimal }
            rule MakeLabel when PeptideBatch { Label from { batch: this, mg: this.quantityMg } }
        """.trimIndent()
        assertTrue(codes(body).contains("F1"), messages(body))

        val nonsense = inverted + "\nshape Odd = Origin where bogus is empty\nnever (Origin where alsoBogus > 1)"
        assertEquals(listOf("F1", "F1"), codes(nonsense), messages(nonsense))
    }

    // ── B2, retired: the batch and its origin arrive in one commit (OQ63 §6.1) ──

    @Test
    fun `B2 retired - a one field named in with lets the batch arrive with its new origin`() {
        // The finding was that a closure only created parts pointing back at
        // their container, so the origin landed a commit earlier and "no origin
        // without its batch" refused the origin's own commit. Naming the `one`
        // field in `with` lets the reference be supplied by value: the origin is
        // created in the batch's commit, the door sees both, and the books rule
        // holds (Reference §6, "A reference supplied by value").
        val src = inverted
            .replace("shape PeptideBatch as act {", "never (Fermentation where peptideBatchs is empty)\n\nshape PeptideBatch as act {")
            .replace("origin: one Origin\n}", "origin: one Origin\n} with origin")
        assertEquals(emptyList(), codes(src), messages(src))
        val sys = system(src)
        sys.scope {
            val strain = sys.accept("Strain", "name" to "s")
            val pep = sys.accept("Peptide", "code" to "P")
            // an origin on its own is still refused: the batch cannot exist yet
            assertIs<CommitResult.Refused>(sys.commit("Fermentation", mapOf("strain" to strain)))
            // arriving with its batch, it is accepted, and the two land together
            val batch = sys.accept("PeptideBatch", "peptide" to pep, "quantityMg" to BigDecimal.ONE,
                parts = mapOf("origin" to listOf(mapOf(VelleSystem.SHAPE_KEY to "Fermentation", "strain" to strain))))
            val ferm = sys.instancesOf("Fermentation").single()
            assertEquals(ferm, sys.get(batch, "origin"))
        }
    }

    // ── B3: the inferred inverse is pluralized with a literal `s` ──

    @Test
    fun `B3 - PeptideBatch's inferred inverse is spelled peptideBatchs`() {
        // Reference §6: "decapitalized and pluralized with `s`" — literally
        // (`Model.computeMembers`). The example declares the readable name as a
        // view on the union (Reference §6, "Renamed and derived collections").
        val literal = inverted + "\nshape Unclaimed = Fermentation where peptideBatchs is empty"
        assertEquals(emptyList(), codes(literal), messages(literal))
        val readable = inverted + "\nshape Unclaimed = Fermentation where peptideBatches is empty"
        assertTrue(codes(readable).contains("F1"), messages(readable))
    }

    // ── B4: narrowing is carried onto a collection filter's source path ──

    @Test
    fun `B4 - origin is Composition licenses origin dot components as a filter source`() {
        // Reference §10: a test to the left of `and` narrows what follows it, the
        // source of a filter included. The example says it this way; filtering over
        // the declared shape and matching the composition by comparison says the same.
        val narrowed = inverted + "\nnever (PeptideBatch where origin is Composition and exists (origin.components where source.peptide != this.peptide))"
        assertEquals(emptyList(), codes(narrowed), messages(narrowed))
        val declared = inverted + "\nnever (PeptideBatch where exists (Component where composition == this.origin and source.peptide != this.peptide))"
        assertEquals(emptyList(), codes(declared), messages(declared))
    }

    // ── B5: a field read through a `many` hop validates and cannot be evaluated ──

    private fun chain(inputs: String) = inverted.replace(
        "origin: one Origin",
        "origin: one Origin\n            $inputs",
    )

    @Test
    fun `B5 - the batches a mixture drew from, as a derived collection, has no evaluable spelling`() {
        // Both spellings of "the source of each component" pass the validator;
        // the evaluator reads no field through a collection. The spelling that
        // runs is from the source side, `(PeptideBatch where exists (components
        // where composition == this.origin))`, and the ancestor set is a walk
        // over it (`lineage` in batches.velle, Reference §7).
        val filtered = chain("inputs: many PeptideBatch = (Component where composition == this.origin).source")
        val narrowed = chain("inputs: many PeptideBatch = if origin is Composition then origin.components.source else empty")
        for (src in listOf(filtered, narrowed)) {
            assertEquals(emptyList(), codes(src), messages(src))
            val sys = system(src)
            sys.scope {
                val pep = sys.accept("Peptide", "code" to "P")
                val strain = sys.accept("Strain", "name" to "s")
                val ferm = sys.accept("Fermentation", "strain" to strain)
                val b1 = sys.accept("PeptideBatch", "peptide" to pep, "quantityMg" to BigDecimal.TEN, "origin" to ferm)
                val mix = sys.accept("Composition", "mixedOn" to LocalDate.of(2026, 4, 1),
                    parts = mapOf("components" to listOf(mapOf("source" to b1, "amountMg" to BigDecimal.ONE))))
                val b2 = sys.accept("PeptideBatch", "peptide" to pep, "quantityMg" to BigDecimal.ONE, "origin" to mix)
                assertFailsWith<VelleRuntimeError> { sys.get(b2, "inputs") }
            }
            }
    }

    // ── B6: V14 sees a derived collection that reads itself through a `many` hop ──

    @Test
    fun `B6 - a derived collection reading itself through a many hop draws V14`() {
        // Reference §19: every static cycle in the definition graph owes a
        // certificate, "and no certificate is a compile error". The read
        // analysis follows `kids.descendants` through the `many`, so the
        // self-read is in V14's definition graph and fails closed.
        val src = """
            shape Node as act {
                name: text
                kids: many Node
                descendants: many Node = kids + kids.descendants
            }
        """.trimIndent()
        assertEquals(listOf("V14"), codes(src), messages(src))
    }
}
