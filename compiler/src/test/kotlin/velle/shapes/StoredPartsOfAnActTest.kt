package velle.shapes

import velle.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A plain `shape` that arrives with an act that is not stored (Reference §6, "Parts that are
 * stored when the act is not"): the part is stored, the act is gone, and the part's field that
 * points at the act is read only while the act is handled.
 */
class StoredPartsOfAnActTest {

    private val delivery = """
        shape Product as act { name: text }

        act Delivery {
            supplier: text
        } with cartons

        shape Carton {
            delivery: one Delivery
            product: one Product
            quantity: integer
        }

        shape Receipt { supplier: text, cartonCount: integer }

        never (Delivery where count(cartons) == 0)

        rule RecordReceipt when Delivery {
            Receipt from { supplier: supplier, cartonCount: count(cartons) }
        }
    """.trimIndent()

    private fun messages(source: String): List<String> = Validator.validate(source).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun system(source: String): VelleSystem {
        assertEquals(emptyList(), messages(source))
        return VelleSystem(Model(Parser.parse(source)))
    }

    private fun VelleSystem.deliverTwoCartons(): Long {
        val tea = assertIs<CommitResult.Accepted>(commit("Product", mapOf("name" to "Tea"))).id
        val cartons = listOf(3, 4).map { quantity -> mapOf("product" to tea, "quantity" to quantity) }
        assertIs<CommitResult.Accepted>(commit("Delivery", mapOf("supplier" to "Acme"), mapOf("cartons" to cartons)))
        return tea
    }

    @Test
    fun `the parts are stored and the act is not`() {
        val system = system(delivery)
        system.scope {
            val tea = system.deliverTwoCartons()
            val cartons = system.instancesOf("Carton")
            assertEquals(listOf(tea, tea), cartons.map { carton -> system.get(carton, "product") })
            assertEquals(2, cartons.size)
            assertNull(system.get(cartons.first(), "delivery"))
            assertEquals(emptyList(), system.instancesOf("Delivery"))
            assertEquals("Acme", system.get(system.instancesOf("Receipt").single(), "supplier"))
        }
    }

    @Test
    fun `a refused act stores no part`() {
        val system = system(delivery + "\nnever (Delivery where exists (cartons where quantity <= 0))")
        system.scope {
            val tea = assertIs<CommitResult.Accepted>(system.commit("Product", mapOf("name" to "Tea"))).id
            val carton = mapOf("product" to tea, "quantity" to 0)
            assertIs<CommitResult.Refused>(system.commit("Delivery", mapOf("supplier" to "Acme"), mapOf("cartons" to listOf(carton))))
            assertEquals(emptyList(), system.instancesOf("Carton"))
        }
    }

    @Test
    fun `a rule on the part reads the act when the part arrives`() {
        val system = system(delivery + "\nshape Label { carton: one Carton, supplier: text }\n" +
            "rule PrintLabel when Carton { Label from { carton: this, supplier: delivery.supplier } }")
        system.scope {
            system.deliverTwoCartons()
            assertEquals(listOf("Acme", "Acme"), system.instancesOf("Label").map { label -> system.get(label, "supplier") })
        }
    }

    @Test
    fun `a stored part carries stored parts of its own`() {
        val nested = delivery.replace("with cartons", "with { cartons with { cartonNotes } }") +
            "\nshape CartonNote { carton: one Carton, words: text }"
        val system = system(nested)
        system.scope {
            val tea = assertIs<CommitResult.Accepted>(system.commit("Product", mapOf("name" to "Tea"))).id
            val carton = mapOf("product" to tea, "quantity" to 1, "cartonNotes" to listOf(mapOf("words" to "dented")))
            assertIs<CommitResult.Accepted>(system.commit("Delivery", mapOf("supplier" to "Acme"), mapOf("cartons" to listOf(carton))))
            assertEquals(system.instancesOf("Carton").single(), system.get(system.instancesOf("CartonNote").single(), "carton"))
        }
        assertContains(messages(nested.replace("shape CartonNote", "transient shape CartonNote")).toString(), "Declare it 'shape CartonNote'")
    }

    @Test
    fun `a part that is not stored carries a stored part`() {
        val source = """
            act Delivery { supplier: text } with { pallets with { cartons } }
            transient shape Pallet { delivery: one Delivery, bay: text }
            shape Carton { pallet: one Pallet, quantity: integer }
            shape Receipt { supplier: text }
            rule RecordReceipt when Delivery { Receipt from { supplier: supplier } }
        """.trimIndent()
        val system = system(source)
        system.scope {
            val pallet = mapOf("bay" to "north", "cartons" to listOf(mapOf("quantity" to 5)))
            assertIs<CommitResult.Accepted>(system.commit("Delivery", mapOf("supplier" to "Acme"), mapOf("pallets" to listOf(pallet))))
            assertEquals(emptyList(), system.instancesOf("Pallet"))
            assertEquals("5", system.get(system.instancesOf("Carton").single(), "quantity").toString())
        }
    }

    @Test
    fun `a stored record arrives by value at a field of the act`() {
        val source = """
            act SignUp { address: one Address, name: text } with address
            shape Address { street: text }
            shape Member { name: text, address: one Address }
            rule Join when SignUp { Member from { name: name, address: address } }
        """.trimIndent()
        val system = system(source)
        system.scope {
            assertIs<CommitResult.Accepted>(system.commit("SignUp", mapOf("name" to "Ada"), mapOf("address" to listOf(mapOf("street" to "Elm")))))
            assertEquals(system.instancesOf("Address").single(), system.get(system.instancesOf("Member").single(), "address"))
        }
    }

    @Test
    fun `kinds of part that share the back-reference are stored by what each declares`() {
        val source = """
            act Update { source: text } with changes
            shape Change { feed: one Update, sku: text }
            shape Listing is Change { name: text }
            transient shape Withdrawal is Change { reason: text }
            shape Heard { sku: text }
            rule Hear when Update { for each change in changes { Heard from { sku: change.sku } } }
        """.trimIndent()
        val system = system(source)
        system.scope {
            val changes = listOf(
                mapOf("@shape" to "Listing", "sku" to "A", "name" to "Tea"),
                mapOf("@shape" to "Withdrawal", "sku" to "B", "reason" to "old"),
            )
            assertIs<CommitResult.Accepted>(system.commit("Update", mapOf("source" to "feed"), mapOf("changes" to changes)))
            assertEquals(listOf("A"), system.instancesOf("Listing").map { listing -> system.get(listing, "sku") })
            assertEquals(emptyList(), system.instancesOf("Withdrawal"))
            assertEquals(setOf<Any?>("A", "B"), system.instancesOf("Heard").map { heard -> system.get(heard, "sku") }.toSet())
        }
    }

    @Test
    fun `the act declares a view over its stored parts`() {
        val source = delivery.replace("supplier: text\n} with cartons", "supplier: text\n    boxes: many Carton = (Carton where delivery == this)\n} with boxes")
            .replace("count(cartons)", "count(boxes)")
        assertEquals(emptyList(), messages(source))
    }

    // ── an act whose stored parts are its whole effect ───────────────────────

    /** The delivery with no rule of its own: the cartons it stores are everything that it does. */
    private val onlyStoresItsParts = delivery.substringBefore("shape Receipt") + "never (Delivery where count(cartons) == 0)"

    @Test
    fun `an act whose parts are stored needs no rule`() {
        val system = system(onlyStoresItsParts)
        system.scope {
            system.deliverTwoCartons()
            assertEquals(2, system.instancesOf("Carton").size)
            assertIs<CommitResult.Refused>(system.commit("Delivery", mapOf("supplier" to "Acme"), mapOf("cartons" to emptyList())))
            assertEquals(2, system.instancesOf("Carton").size)
        }
    }

    @Test
    fun `a rule for the act that brings no parts is enough`() {
        val source = onlyStoresItsParts.replace("never (Delivery where count(cartons) == 0)",
            "shape EmptyDelivery { supplier: text }\n" +
                "rule RecordEmpty when (Delivery where not exists (cartons)) { EmptyDelivery from { supplier: supplier } }")
        assertEquals(emptyList(), messages(source))
    }

    @Test
    fun `an act that can arrive with no stored part is refused by the compiler`() {
        val message = messages(onlyStoresItsParts.substringBefore("never (")).single()
        assertContains(message, "[V18]")
        assertContains(message, "'never (Delivery where count(cartons) == 0)'")
    }

    @Test
    fun `either of two stored parts is enough`() {
        val twoParts = onlyStoresItsParts.replace("with cartons", "with cartons, pallets") + "\nshape Pallet { delivery: one Delivery, code: text }\n"
        assertEquals(emptyList(), messages(twoParts))
        assertEquals(emptyList(), messages(twoParts.replace("count(cartons) == 0", "count(cartons) == 0 and count(pallets) == 0")))
        assertContains(messages(twoParts.replace("never (Delivery where count(cartons) == 0)", "")).single(), "[V18]")
    }

    @Test
    fun `a part that may be of a kind that is not stored is not enough`() {
        val source = """
            act Update { source: text } with changes
            shape Change { feed: one Update, sku: text }
            shape Listing is Change { name: text }
            transient shape Withdrawal is Change { reason: text }
            never (Update where count(changes) == 0)
        """.trimIndent()
        assertContains(messages(source).single(), "[V18]")
        assertEquals(emptyList(), messages(source.replace("transient shape", "shape")))
    }

    @Test
    fun `a record that a field of the act brings is not enough, since the field may name a stored record`() {
        val source = """
            act SignUp { address: one Address, name: text } with address
            shape Address { street: text }
        """.trimIndent()
        assertContains(messages(source).single(), "[V18]")
    }

    // ── what reads the act through the part ──────────────────────────────────

    @Test
    fun `the field that points at the act is not read after the act is gone`() {
        val readers = listOf(
            "shape FromAcme = Carton where delivery.supplier == \"Acme\"",
            "never (Carton where delivery.supplier == \"\")",
            "never (Receipt where exists (Carton where delivery.supplier == \"\"))",
            "shape Label { supplier: text }\nrule PrintLabel when Carton after commit { Label from { supplier: delivery.supplier } }",
            "shape Label { supplier: text }\nrule PrintLabel when deleted Carton { Label from { supplier: delivery.supplier } }",
            "shape Recount as act { carton: one Carton, supplier: text = carton.delivery.supplier }",
        )
        for (reader in readers) assertContains(messages("$delivery\n$reader").toString(), "'Carton.delivery'", message = reader)
    }

    @Test
    fun `no other stored field points at the act`() {
        assertContains(messages("$delivery\nshape Claim { delivery: one Delivery }").toString(), "[V17] 'Claim.delivery' references act 'Delivery'")
    }

    @Test
    fun `a stored part arrives only with the act its field points at`() {
        val alsoAnAct = delivery.replace("shape Carton {", "shape Carton as act {")
        assertContains(messages(alsoAnAct).toString(), "[V22] 'Carton' arrives with the act 'Delivery'")
        val alsoOfAnother = delivery.replace("    quantity: integer\n}", "    quantity: integer\n    pallet: one Pallet\n}") +
            "\nshape Pallet as act { bay: text } with cartons"
        assertContains(messages(alsoOfAnother).toString(), "[V22] 'Carton' arrives with the act 'Delivery'")
    }

    @Test
    fun `a rule creates the same shape only when the field may be absent or the act is at hand`() {
        val restock = "\nshape Restock as act { product: one Product }\nrule AddCarton when Restock { Carton from { product: product, quantity: 1, delivery: none } }"
        assertContains(messages(delivery + restock).toString(), "delivery")
        val system = system(delivery.replace("delivery: one Delivery", "delivery: one Delivery?") + restock)
        system.scope {
            val tea = system.deliverTwoCartons()
            assertIs<CommitResult.Accepted>(system.commit("Restock", mapOf("product" to tea)))
            assertEquals(3, system.instancesOf("Carton").size)
        }
        val spare = delivery.replace(", cartonCount: integer", "").replace(", cartonCount: count(cartons)", "") +
            "\nrule AddSpare when Delivery { Carton from { delivery: this, product: first(cartons by quantity).product, quantity: 0 } }"
        val supplying = system(spare)
        supplying.scope {
            supplying.deliverTwoCartons()
            assertEquals(3, supplying.instancesOf("Carton").size)
        }
    }

    // ── the generated surface ────────────────────────────────────────────────

    @Test
    fun `the record has no field for the act, and the input gives none`() {
        val generated = Codegen.generate(delivery, "Deliveries")
        assertFalse("delivery" in generated.substringAfter("data class Carton(").substringBefore(")"))
        assertContains(generated.substringAfter("data class NewDelivery(").substringBefore(")"), "cartons")
        assertFalse("\"delivery\"" in StoreGen.generate(delivery, "Deliveries"))
    }
}
