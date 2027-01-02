package velle.runtime

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The lookup pattern (wiki/Normative/patterns.md, "An act that names a record by its
 * values"): a selection written in a rule's `from`, finding the record an act's
 * identifying values mean, run through the runtime. The specs are those of
 * `working-docs/examples/survey/09-lookup-*.velle`. Each test prints what the
 * runtime did, so the survey README can quote it.
 */
class LookupProbeTest {

    private val entryAndSubmission = """
        shape Entry as act {
            key: text
            initialLabel: text
            arrivals: many Arrival = (Arrival where entry == this)
        }

        shape Submission as act {
            entryKey: text
            newLabel: text?
        }

        shape Arrival {
            submission: one Submission
            entry: one Entry
        }

        shape Unpaired = Submission where not exists Arrival for this
    """

    private fun system(src: String): VelleSystem {
        val model = Model(Parser.parse(src))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        return VelleSystem(model)
    }

    private fun report(label: String, r: Result<CommitResult>) {
        val text = r.fold(
            onSuccess = { "$it" },
            onFailure = { "${it::class.simpleName}: ${it.message}" },
        )
        println("PROBE $label -> $text")
    }

    @Test
    fun `first with both constraints, a key that exists, pairs the submission with its entry`() {
        val sys = system(entryAndSubmission + """
            never (Submission where not exists (Entry where key == this.entryKey))
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            val plot = assertIs<CommitResult.Accepted>(sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "a"))).id
            val sub = assertIs<CommitResult.Accepted>(sys.commit("Submission", mapOf("entryKey" to "PLOT-0417"))).id
            val arrivals = sys.instancesOf("Arrival")
            assertEquals(1, arrivals.size)
            assertEquals(sub, sys.get(arrivals.single(), "submission"))
            assertEquals(plot, sys.get(arrivals.single(), "entry"))
            println("PROBE first/good-key -> Accepted; Arrival(submission=$sub, entry=$plot)")
        }
    }

    @Test
    fun `first with both constraints, a key no entry has, is refused at the door`() {
        val sys = system(entryAndSubmission + """
            never (Submission where not exists (Entry where key == this.entryKey))
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            val r = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("first/bad-key/with-existence-never", r)
            assertIs<CommitResult.Refused>(r.getOrThrow())
            assertEquals(0, sys.instancesOf("Arrival").size)
        }
    }

    @Test
    fun `first with no existence constraint, a key no entry has`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            val r = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("first/bad-key/no-existence-never", r)
            // `first` over an empty selection is absent, and the `from` would store the absence
            // in a required `one Entry`. The firing fails, the commit is undone, and the act
            // comes back refused naming the rule (Reference §14). The existence `never` is what
            // keeps this case out.
            val refused = assertIs<CommitResult.Refused>(r.getOrThrow())
            assertTrue(refused.reason.startsWith("rule 'RecordArrival' did not fire: 'Arrival.entry' is required"), refused.reason)
            assertEquals(0, sys.instancesOf("Submission").size)
            assertEquals(0, sys.instancesOf("Arrival").size)
        }
    }

    @Test
    fun `first with no uniqueness constraint and two entries sharing the key`() {
        val sys = system(entryAndSubmission + """
            never (Submission where not exists (Entry where key == this.entryKey))
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "a"))
            sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "b"))
            val r = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-0417")) }
            report("first/two-entries-share-key", r)
            println("PROBE first/two-entries-share-key -> submissions=${sys.instancesOf("Submission").size} arrivals=${sys.instancesOf("Arrival").size}")
        }
    }

    @Test
    fun `a second rule reads the entry through the pairing record`() {
        val sys = system(entryAndSubmission + """
            never (Submission where not exists (Entry where key == this.entryKey))
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
            shape Outcome {
                submission: one Submission
                entry: one Entry
                label: text
            }
            shape Relabel = Submission where newLabel is some and exists Arrival for this and not exists Outcome for this
            rule ApplyRelabel when Relabel {
                Outcome from { submission: this, entry: (Arrival for this).entry, label: newLabel }
            }
        """)
        sys.scope {
            val plot = assertIs<CommitResult.Accepted>(sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "a"))).id
            val r = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-0417", "newLabel" to "b")) }
            report("read-through-pairing", r)
            val outcomes = sys.instancesOf("Outcome")
            println("PROBE read-through-pairing -> arrivals=${sys.instancesOf("Arrival").size} outcomes=${outcomes.size} outcome.entry=${outcomes.map { sys.get(it, "entry") }}")
            assertIs<CommitResult.Accepted>(r.getOrThrow())
            assertEquals(1, outcomes.size)
            assertEquals(plot, sys.get(outcomes.single(), "entry"))
        }
    }

    private val guardedRule = """
            rule RecordArrival when (Unpaired where exists (Entry where key == this.entryKey)) {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
    """

    @Test
    fun `a never on Unpaired with an unguarded rule, a key no entry has`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
            never (Unpaired)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            val committed = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("never-unpaired/unguarded/bad-key", committed)
            println("PROBE never-unpaired/unguarded/bad-key -> submissions=${sys.instancesOf("Submission").size}")
            // the firing fails before the transaction ends, so the `never` on Unpaired does not speak
            val refused = assertIs<CommitResult.Refused>(committed.getOrThrow())
            assertTrue(refused.reason.startsWith("rule 'RecordArrival' did not fire: 'Arrival.entry' is required"), refused.reason)
        }
    }

    @Test
    fun `a never on Unpaired with a guarded rule, a key that exists`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
            never (Unpaired)
        """ + guardedRule)
        sys.scope {
            sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "a"))
            val committed = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-0417")) }
            report("never-unpaired/guarded/good-key", committed)
            println("PROBE never-unpaired/guarded/good-key -> arrivals=${sys.instancesOf("Arrival").size}")
            assertIs<CommitResult.Accepted>(committed.getOrThrow())
            assertEquals(1, sys.instancesOf("Arrival").size)
        }
    }

    @Test
    fun `a never on Unpaired with a guarded rule, a key no entry has`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
            never (Unpaired)
        """ + guardedRule)
        sys.scope {
            val committed = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("never-unpaired/guarded/bad-key", committed)
            println("PROBE never-unpaired/guarded/bad-key -> submissions=${sys.instancesOf("Submission").size}")
            // the rule stands aside, the submission is still Unpaired at the transaction end, and the `never` refuses it
            val refused = assertIs<CommitResult.Refused>(committed.getOrThrow())
            assertTrue(refused.reason.startsWith("Submission refused: this Submission would be an Unpaired"), refused.reason)
            assertEquals(0, sys.instancesOf("Submission").size)
        }
    }

    @Test
    fun `a guarded rule and no never on Unpaired, a key no entry has`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
        """ + guardedRule)
        sys.scope {
            val committed = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("no-never/guarded/bad-key", committed)
            println("PROBE no-never/guarded/bad-key -> submissions=${sys.instancesOf("Submission").size} arrivals=${sys.instancesOf("Arrival").size}")
            // with the rule guarded and no `never`, the submission naming no entry is accepted and stays unpaired
            assertIs<CommitResult.Accepted>(committed.getOrThrow())
            assertEquals(1, sys.instancesOf("Submission").size)
            assertEquals(0, sys.instancesOf("Arrival").size)
        }
    }

    @Test
    fun `a never on Unpaired with a guarded rule over a unique key`() {
        val sys = system("""
            shape Entry as act {
                key: text unique
                initialLabel: text
            }
            shape Submission as act {
                entryKey: text
                newLabel: text?
            }
            shape Arrival {
                submission: one Submission
                entry: one Entry
            }
            shape Unpaired = Submission where not exists Arrival for this
            never (Unpaired)
            rule RecordArrival when (Unpaired where exists (Entry where key == this.entryKey)) {
                Arrival from { submission: this, entry: (Entry where key == this.entryKey) }
            }
        """)
        sys.scope {
            sys.commit("Entry", mapOf("key" to "PLOT-0417", "initialLabel" to "a"))
            assertIs<CommitResult.Accepted>(sys.commit("Submission", mapOf("entryKey" to "PLOT-0417")))
            assertEquals(1, sys.instancesOf("Arrival").size)
            val refused = assertIs<CommitResult.Refused>(sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")))
            assertTrue(refused.reason.startsWith("Submission refused: this Submission would be an Unpaired"), refused.reason)
            assertEquals(1, sys.instancesOf("Submission").size)
        }
    }

    @Test
    fun `the lookup behind after commit, a key no entry has`() {
        val sys = system(entryAndSubmission + """
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired after commit, Hourly {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """)
        sys.scope {
            val committed = runCatching { sys.commit("Submission", mapOf("entryKey" to "PLOT-9999")) }
            report("after-commit/bad-key", committed)
            println("PROBE after-commit/bad-key -> submissions=${sys.instancesOf("Submission").size} arrivals=${sys.instancesOf("Arrival").size}")
            // the act stands; the miss is a failure on the result, not a refusal
            val accepted = assertIs<CommitResult.Accepted>(committed.getOrThrow())
            assertEquals("RecordArrival", accepted.afterCommitFailures.single().rule)
            assertEquals(1, sys.instancesOf("Submission").size)
            assertEquals(0, sys.instancesOf("Arrival").size)
        }
    }

    @Test
    fun `the singular for query with a text subject is refused by the validator`() {
        val diags = Validator.validate(entryAndSubmission + """
            never (Submission where not exists (Entry where key == this.entryKey))
            never (Entry where count(Entry where key == this.key) > 1)
            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: (Entry for this.entryKey) }
            }
        """)
        println("PROBE for/text-subject -> $diags")
        // the subject after `for` is a record; a text there is the F2 that names the selection to write
        assertTrue(diags.any { it.code == "F2" && it.message.contains("the subject after 'for' is a record") }, "expected an F2, got: $diags")
    }
}
