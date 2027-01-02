package velle.sqlite

import velle.CommitResult
import velle.Model
import velle.Parser
import velle.Ref
import velle.Validator
import velle.VelleRuntimeError
import velle.VelleSystem
import java.math.BigDecimal
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * What a read answers today after a row is changed or removed with SQL of the
 * engineer's own, outside any commit (OQ154). Each test makes one such change
 * to the tables of a `Drug` and an `Interaction` that points at it, then reads
 * through the runtime. These pin what runs, not what should.
 */
class OutsideChangeProbeTest {

    private val connection: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    @AfterTest
    fun close() = connection.close()

    private val drugsAndInteractions = """
        shape Drug as act { name: text, strength: integer }
        shape Interaction as act {
            drug: one Drug
            note: text
            drugName: text = drug.name
        }
        never (Drug where strength < 0)
    """

    private val system: VelleSystem = run {
        val declarations = Parser.parse(drugsAndInteractions)
        val found = Validator.validate(declarations)
        check(found.isEmpty()) { found.toString() }
        VelleSystem(Model(declarations)).also { built -> SqliteStore.attach(built, connection) }
    }

    private fun committed(shape: String, fields: Map<String, Any?>): Ref.Persisted = system.scope {
        system.refFor((system.commit(shape, fields) as CommitResult.Accepted).id)
    }

    private val drug: Ref.Persisted = committed("Drug", mapOf("name" to "Warfarin", "strength" to 5))
    private val interaction: Ref.Persisted =
        system.scope { committed("Interaction", mapOf("drug" to system.idOf(drug), "note" to "bleeding")) }

    private fun outsideVelle(statement: String) {
        connection.createStatement().use { direct -> direct.executeUpdate(statement) }
    }

    /**
     * Removes a row the way a connection that does not enforce foreign keys does: SQLite
     * enforces them only on a connection that turns them on, and the store turns them on
     * for its own. The pragma has no effect inside a transaction, and none is open here.
     */
    private fun outsideVelleWithoutForeignKeys(statement: String) {
        outsideVelle("PRAGMA foreign_keys = OFF")
        try {
            outsideVelle(statement)
        } finally {
            outsideVelle("PRAGMA foreign_keys = ON")
        }
    }

    private fun read(record: Ref.Persisted, member: String): Any? = system.scope { system.get(system.idOf(record), member) }

    @Test
    fun `a value that breaks a never is read as it stands, with no error`() {
        outsideVelle("""UPDATE "drug" SET strength = -5""")
        assertEquals(BigDecimal(-5), read(drug, "strength"))
    }

    @Test
    fun `a text in an integer column is read as zero, with no error`() {
        outsideVelle("""UPDATE "drug" SET strength = 'strong'""")
        assertEquals(BigDecimal.ZERO, read(drug, "strength"))
    }

    @Test
    fun `a required field emptied is read as absent, with no error`() {
        outsideVelle("""UPDATE "drug" SET name = NULL""")
        assertNull(read(drug, "name"))
        assertNull(read(interaction, "drugName"), "and so is a member derived from it")
    }

    @Test
    fun `a required reference emptied is read as absent, with no error`() {
        outsideVelle("""UPDATE "interaction" SET drug = NULL""")
        assertNull(read(interaction, "drug"))
    }

    @Test
    fun `removing a row a reference holds is refused on a connection that enforces foreign keys`() {
        assertFailsWith<java.sql.SQLException> { outsideVelle("""DELETE FROM "drug"""") }
        assertEquals("Warfarin", read(drug, "name"))
    }

    @Test
    fun `a reference to a removed row is still read as a reference, with no error`() {
        // no rule deletes a Drug, so the runtime does not look for the row before answering
        outsideVelleWithoutForeignKeys("""DELETE FROM "drug"""")
        system.scope { assertEquals(drug, system.refFor(system.get(system.idOf(interaction), "drug") as Long)) }
    }

    @Test
    fun `a member derived through a removed row fails naming the runtime's private number for it`() {
        outsideVelleWithoutForeignKeys("""DELETE FROM "drug"""")
        val failure = assertFailsWith<VelleRuntimeError> { read(interaction, "drugName") }
        assertEquals(true, failure.message!!.matches(Regex("missing instance \\d+")), failure.message)
    }

    @Test
    fun `a removed row read by its own reference fails naming the runtime's private number for it`() {
        outsideVelleWithoutForeignKeys("""DELETE FROM "drug"""")
        val failure = assertFailsWith<IllegalArgumentException> { read(drug, "name") }
        assertEquals(true, failure.message!!.matches(Regex("no instance \\d+")), failure.message)
    }
}
