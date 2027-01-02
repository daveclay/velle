package velle.shapes

import velle.*
import kotlin.test.Test

/**
 * Probe: what Velle does today when a rule writes a frozen field during the transaction that freezes the field
 * (Reference §8, "Frozen fields"). Prints the validator's diagnostics and the runtime's outcome for each spec.
 */
class FrozenFieldEnteringCommitProbeTest {

    /** The freeze comes from an arriving `Issuance`; [tidyRule] is the rule that writes the frozen field. */
    private fun issuedByAct(tidyRule: String) = """
        shape Invoice {
            billingAddress: text
        }
        shape Issuance as act {
            invoice: one Invoice
        }
        shape CreateInvoice as act {
            address: text
        }
        rule Create when CreateInvoice {
            Invoice from { billingAddress: address }
        }
        shape IssuedInvoice = Invoice where exists Issuance for this {
            frozen billingAddress
        }
        $tidyRule
    """.trimIndent()

    private val tidyOnIssuance = issuedByAct("""
        rule TidyOnIssue when Issuance {
            invoice.billingAddress = trim(invoice.billingAddress)
        }
    """.trimIndent())

    private val tidyOnEntry = issuedByAct("""
        rule TidyOnEntry when IssuedInvoice {
            billingAddress = trim(billingAddress)
        }
    """.trimIndent())

    /** The rule's own body makes the invoice a member and writes the frozen field in the same commit. */
    private val tidyInTheIssuingRule = """
        shape Invoice {
            billingAddress: text
            issued: boolean initially false
        }
        shape CreateInvoice as act {
            address: text
        }
        rule Create when CreateInvoice {
            Invoice from { billingAddress: address }
        }
        act Issue {
            invoice: one Invoice
        }
        shape IssuedInvoice = Invoice where issued {
            frozen billingAddress
        }
        rule ApplyIssue when (Issue where not invoice.issued) {
            invoice.issued = true
            invoice.billingAddress = trim(invoice.billingAddress)
        }
    """.trimIndent()

    /** The same issuing rule with its two statements in the other order. */
    private val tidyInTheIssuingRuleTidyFirst = tidyInTheIssuingRule.replace(
        "invoice.issued = true\n    invoice.billingAddress = trim(invoice.billingAddress)",
        "invoice.billingAddress = trim(invoice.billingAddress)\n    invoice.issued = true",
    )

    private fun report(label: String, source: String, issueAct: String) {
        println("=== $label")
        Validator.validate(source).forEach { diagnostic -> println("  [${diagnostic.code}] ${diagnostic.message}") }
        val outcome = runCatching {
            val system = VelleSystem(Model(Parser.parse(source)))
            system.commit("CreateInvoice", mapOf("address" to "  1 Main St  "))
            val invoiceId = system.instancesOf("Invoice").single()
            val issued = system.commit(issueAct, mapOf("invoice" to invoiceId))
            println("  commit result: $issued")
            val invoiceAfter = system.instancesOf("Invoice").single()
            "address now '${system.get(invoiceAfter, "billingAddress")}', issued member: ${system.isMember(invoiceAfter, "IssuedInvoice")}"
        }
        println("  runtime: ${outcome.getOrElse { error -> "${error::class.simpleName}: ${error.message}" }}")
    }

    @Test
    fun probe() {
        report("A: rule reacting to the Issuance", tidyOnIssuance, "Issuance")
        report("B: rule reacting to entry into IssuedInvoice", tidyOnEntry, "Issuance")
        report("C: the issuing rule tidies in its own body", tidyInTheIssuingRule, "Issue")
        report("D: as C, with the tidy written before the issue", tidyInTheIssuingRuleTidyFirst, "Issue")
    }
}
