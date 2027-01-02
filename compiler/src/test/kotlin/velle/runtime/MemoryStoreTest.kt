package velle.runtime

import velle.*
import velle.support.FailureCollector
import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The store a system runs over until another is connected (`MemoryStore`): the
 * rows outlive every scope while the handles die with theirs, two envelopes on
 * one queue key take turns, and reads run beside each other.
 */
class MemoryStoreTest {

    private val spec = """
        shape Account as act { owner: text, balance: decimal initially 0 }
        shape Deposit as act { account: one Account, amount: decimal }
        rule ApplyDeposit when Deposit { account.balance = account.balance + amount }
    """.trimIndent()

    private fun system(): VelleSystem {
        val model = Model(Parser.parse(spec))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        return VelleSystem(model)
    }

    private fun accepted(r: CommitResult): Ref.Persisted =
        assertIs<CommitResult.Accepted>(r, "refused: $r").ref ?: error("transient")

    @Test
    fun `rows outlive the scope that made them, and handles do not`() {
        val sys = system()
        val account = sys.scope { accepted(sys.commit("Account", mapOf("owner" to "Ada"))) }
        assertEquals(0, sys.liveHandles, "the scope dropped its handles")
        sys.scope {
            val id = sys.idOf(account)
            assertEquals("Ada", sys.get(id, "owner"))
            assertEquals(listOf(id), sys.instancesOf("Account"))
        }
        assertEquals(0, sys.liveHandles)
    }

    @Test
    fun `two envelopes on one queue key take turns - no deposit is lost`() {
        val sys = system()
        val failed = FailureCollector()
        sys.listen(failed)
        val account = sys.scope { accepted(sys.commit("Account", mapOf("owner" to "Ada"))) }
        val threads = 8
        val perThread = 25
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val futures = (1..threads).map {
            pool.submit {
                start.await()
                repeat(perThread) {
                    sys.scope {
                        accepted(sys.commit("Deposit", mapOf("account" to sys.idOf(account), "amount" to BigDecimal.ONE)))
                    }
                }
            }
        }
        start.countDown()
        futures.forEach { it.get(60, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(emptyList(), failed.failures)
        sys.scope {
            val balance = sys.get(sys.idOf(account), "balance") as BigDecimal
            assertEquals(0, BigDecimal(threads * perThread).compareTo(balance), "every deposit landed: $balance")
        }
    }

    private val bookings = """
        shape BookNow as act { slot: text }
        shape Reservation { slot: text }
        never (Reservation where exists (Reservation as other where other.slot == this.slot and not (other == this)))
        rule ApplyBooking when BookNow { Reservation from { slot: slot } }
    """.trimIndent()

    @Test
    fun `acts whose rule commits one unique value take turns - the constraint holds under contention`() {
        // the Reservation is created by the rule, not by the act; the envelope keys on the slot the rule
        // will copy from the act (AdmissionKeysTest), so two bookings of one slot never run together
        val model = Model(Parser.parse(bookings))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        val sys = VelleSystem(model)
        val gate = CountDownLatch(1)
        val results = java.util.Collections.synchronizedList(mutableListOf<CommitResult>())
        val threads = (1..8).map { Thread { gate.await(); results.add(sys.commit("BookNow", mapOf("slot" to "Fri 09:00"))) } }
        threads.forEach { it.start() }
        gate.countDown()
        threads.forEach { it.join(30_000) }
        assertEquals(1, results.count { it is CommitResult.Accepted }, "one booking of the slot is accepted: $results")
        assertEquals(7, results.count { it is CommitResult.Refused }, "the rest are refused by the constraint")
        sys.scope { assertEquals(1, sys.instancesOf("Reservation").size) }
    }

    @Test
    fun `reads run beside each other`() {
        val sys = system()
        val account = sys.scope { accepted(sys.commit("Account", mapOf("owner" to "Ada"))) }
        val pool = Executors.newFixedThreadPool(2)
        val bothReading = CountDownLatch(2)
        val readers = (1..2).map {
            pool.submit {
                sys.scope {
                    assertEquals("Ada", sys.get(sys.idOf(account), "owner")) // the read unit is open now
                    bothReading.countDown()
                    assertTrue(bothReading.await(10, TimeUnit.SECONDS), "a read waited for another read")
                }
            }
        }
        readers.forEach { it.get(20, TimeUnit.SECONDS) }
        pool.shutdown()
    }

    @Test
    fun `a read sees a commit whole or not at all`() {
        val sys = system()
        val account = sys.scope { accepted(sys.commit("Account", mapOf("owner" to "Ada"))) }
        val pool = Executors.newFixedThreadPool(2)
        val stop = CountDownLatch(1)
        val writer = pool.submit {
            repeat(200) {
                sys.scope { accepted(sys.commit("Deposit", mapOf("account" to sys.idOf(account), "amount" to BigDecimal.ONE))) }
            }
            stop.countDown()
        }
        val reader = pool.submit {
            while (stop.count > 0) {
                sys.scope {
                    val id = sys.idOf(account)
                    // the balance and the number of deposits are two rows read in one unit: they agree
                    val balance = sys.get(id, "balance") as BigDecimal
                    val deposits = sys.instancesOf("Deposit").size
                    assertEquals(0, BigDecimal(deposits).compareTo(balance), "a read saw $deposits deposits and a balance of $balance")
                }
            }
        }
        writer.get(60, TimeUnit.SECONDS)
        reader.get(60, TimeUnit.SECONDS)
        pool.shutdown()
    }

    private val pointedAtSpec = """
        shape Seller as act { name: text }
        shape Post as act { title: text }
        shape Photo as act { caption: text }
        shape Content = Post or Photo
        shape Listing as act { title: text, seller: one Seller? initially required }
        shape Bookmark as act { label: text, target: one Content? }
        shape Shelf as act { label: text, sellers: many Seller }
        act CloseAccount { seller: one Seller }
        rule ApplyClose when CloseAccount { delete seller }
        act RemovePost { post: one Post }
        rule ApplyRemovePost when RemovePost { delete post }
    """.trimIndent()

    @Test
    fun `deleting a record empties every stored reference at it`() {
        val model = Model(Parser.parse(pointedAtSpec))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        val sys = VelleSystem(model)
        val store = MemoryStore(model)
        sys.connect(store, store, store)
        sys.scope {
            val ada = accepted(sys.commit("Seller", mapOf("name" to "Ada")))
            val bea = accepted(sys.commit("Seller", mapOf("name" to "Bea")))
            val post = accepted(sys.commit("Post", mapOf("title" to "Hello")))
            val photo = accepted(sys.commit("Photo", mapOf("caption" to "Sunset")))
            accepted(sys.commit("Listing", mapOf("title" to "Lamp", "seller" to sys.idOf(ada))))
            accepted(sys.commit("Bookmark", mapOf("label" to "on the post", "target" to sys.idOf(post))))
            accepted(sys.commit("Bookmark", mapOf("label" to "on the photo", "target" to sys.idOf(photo))))
            accepted(sys.commit("Shelf", mapOf("label" to "all", "sellers" to listOf(sys.idOf(ada), sys.idOf(bea)))))

            assertIs<CommitResult.Accepted>(sys.commit("CloseAccount", mapOf("seller" to sys.idOf(ada))))
            assertIs<CommitResult.Accepted>(sys.commit("RemovePost", mapOf("post" to sys.idOf(post))))

            assertEquals(null, store.fetchAll("Listing").single().fields["seller"], "a `one` field holds nothing")
            val targetByLabel = store.fetchAll("Bookmark").associate { bookmark -> bookmark.fields["label"] to bookmark.fields["target"] }
            assertEquals(mapOf<Any?, Any?>("on the post" to null, "on the photo" to photo), targetByLabel)
            assertEquals(listOf<Any?>(bea), store.fetchAll("Shelf").single().fields["sellers"], "a `many` field loses the member")
        }
    }
}
