#!/usr/bin/env python3
"""
Probe for OQ282: what Z3 costs, in steps, to reason about `count` as a solver function of the condition that picks
its records, with the condition written two ways:

  lambda  the condition is a Z3 lambda, an array from a record's number to whether the record meets it.
  forall  the condition is a declared array, stated equal to the condition for every record with `forall`. This is
          the only way JavaSMT 7.0.0 can build it (compiler/src/test/kotlin/velle/solver/CountOfAConditionProbeTest.kt).

Each case is written once, in the lambda form. The forall form is derived from it: each lambda becomes an array
function of the records it reads from the lambdas around it, defined by a `forall`. The script writes both forms of
every case into lambda/ and forall/ beside it, runs each through the `z3` command line with the step limit the
compiler uses (rlimit 200000, compiler/src/main/kotlin/velle/solver/Solver.kt), and writes results.txt.

Run from this folder:  python3 lambda_vs_forall.py
"""
import os
import re
import subprocess

STEP_LIMIT = 200_000

DECLARATIONS = """
(declare-fun invoiceOf (Int) Int)
(declare-fun amountOf (Int) Real)
(declare-fun paymentOf (Int) Int)
(declare-fun refundAmountOf (Int) Real)
(declare-fun refundOf (Int) Int)
(declare-fun thisInvoice () Int)
(declare-fun otherInvoice () Int)
(declare-fun count ((Array Int Bool)) Int)
"""

# Conditions on a payment `p` of an invoice. A refund points at a payment through `paymentOf`, and an approval
# points at a refund through `refundOf`.
PAYMENTS_OF_THIS_ABOVE_5 = "(lambda ((p Int)) (and (= (invoiceOf p) thisInvoice) (> (amountOf p) 5.0)))"
PAYMENTS_OF_THIS_ABOVE_5_AND_3 = "(lambda ((p Int)) (and (> (amountOf p) 5.0) (> (amountOf p) 3.0) (= (invoiceOf p) thisInvoice)))"
PAYMENTS_OF_THIS_ABOVE_6 = "(lambda ((p Int)) (and (= (invoiceOf p) thisInvoice) (> (amountOf p) 6.0)))"
PAYMENTS_OF_THIS = "(lambda ((p Int)) (= (invoiceOf p) thisInvoice))"
PAYMENTS_OF_OTHER = "(lambda ((p Int)) (= (invoiceOf p) otherInvoice))"

REFUNDS_OF_P = "(lambda ((r Int)) (= (paymentOf r) p))"
REFUNDS_OF_P_SPELLED_OTHERWISE = "(lambda ((r Int)) (and (or (> (refundAmountOf r) 5.0) (<= (refundAmountOf r) 5.0)) (= p (paymentOf r))))"

APPROVALS_OF_R = "(lambda ((a Int)) (= (refundOf a) r))"
APPROVALS_OF_R_SPELLED_OTHERWISE = "(lambda ((a Int)) (and (= r (refundOf a)) (not (not (= (refundOf a) r)))))"


def refunded_payments_of_this(refunds, at_least):
    return f"(lambda ((p Int)) (and (= (invoiceOf p) thisInvoice) (> (count {refunds}) {at_least})))"


def refunded_payments_of_this_reordered(refunds, at_least):
    return f"(lambda ((p Int)) (and (> (count {refunds}) {at_least}) (= thisInvoice (invoiceOf p))))"


def approved_refunds_of_p(approvals):
    return f"(lambda ((r Int)) (and (= (paymentOf r) p) (> (count {approvals}) 0)))"


def payments_with_approved_refunds(refunds):
    return f"(lambda ((p Int)) (and (= (invoiceOf p) thisInvoice) (> (count {refunds}) 0)))"


def payments_with_approved_refunds_reordered(refunds):
    return f"(lambda ((p Int)) (and (> (count {refunds}) 0) (= thisInvoice (invoiceOf p))))"


# Each case: a name, the facts asserted, and the answer expected. Every case asks whether one count can be above zero
# while another is zero.
def differing_counts(first, second, extra="true"):
    return [extra, f"(> (count {first}) 0)", f"(= (count {second}) 0)"]


CASES = [
    ("depth 1, same records spelled otherwise", differing_counts(PAYMENTS_OF_THIS_ABOVE_5, PAYMENTS_OF_THIS_ABOVE_5_AND_3), "unsat"),
    ("depth 1, different records", differing_counts(PAYMENTS_OF_THIS_ABOVE_5, PAYMENTS_OF_THIS_ABOVE_6), "sat"),
    ("depth 1, invoices made equal outside the counts", differing_counts(PAYMENTS_OF_THIS, PAYMENTS_OF_OTHER, "(= thisInvoice otherInvoice)"), "unsat"),
    ("depth 2, same records spelled otherwise",
     differing_counts(refunded_payments_of_this(REFUNDS_OF_P, 0), refunded_payments_of_this_reordered(REFUNDS_OF_P_SPELLED_OTHERWISE, 0)), "unsat"),
    ("depth 2, different records",
     differing_counts(refunded_payments_of_this(REFUNDS_OF_P, 0), refunded_payments_of_this(REFUNDS_OF_P, 1)), "sat"),
    ("depth 3, same records spelled otherwise",
     differing_counts(payments_with_approved_refunds(approved_refunds_of_p(APPROVALS_OF_R)),
                      payments_with_approved_refunds_reordered(approved_refunds_of_p(APPROVALS_OF_R_SPELLED_OTHERWISE))), "unsat"),
    ("depth 3, different records",
     differing_counts(payments_with_approved_refunds(approved_refunds_of_p(APPROVALS_OF_R)),
                      payments_with_approved_refunds(approved_refunds_of_p("(lambda ((a Int)) false)"))), "sat"),
]


# ── reading and writing s-expressions ────────────────────────────────────────

def parse(text):
    tokens = re.findall(r"\(|\)|[^\s()]+", text)
    position = 0

    def read():
        nonlocal position
        token = tokens[position]
        position += 1
        if token != "(":
            return token
        items = []
        while tokens[position] != ")":
            items.append(read())
        position += 1
        return items

    return read()


def printed(expression):
    if isinstance(expression, str):
        return expression
    return "(" + " ".join(printed(item) for item in expression) + ")"


# ── the forall form ─────────────────────────────────────────────────────────

class ForallForm:
    """Rewrites each lambda as an array function of the variables it reads from the lambdas around it."""

    def __init__(self):
        self.declarations = []
        self.definitions = []

    def rewritten(self, expression, enclosing_variables):
        if isinstance(expression, str):
            return expression
        if expression and expression[0] == "lambda":
            return self.array_for(expression, enclosing_variables)
        return [self.rewritten(item, enclosing_variables) for item in expression]

    def array_for(self, lambda_expression, enclosing_variables):
        _, bound, body = lambda_expression
        bound_name, bound_sort = bound[0]
        inner_variables = enclosing_variables + [bound_name]
        rewritten_body = self.rewritten(body, inner_variables)
        read_from_outside = [name for name in enclosing_variables if mentions(body, name)]
        name = f"members{len(self.declarations)}"
        sorts = " ".join("Int" for _ in read_from_outside)
        self.declarations.append(f"(declare-fun {name} ({sorts}) (Array Int Bool))")
        applied = name if not read_from_outside else "(" + " ".join([name] + read_from_outside) + ")"
        quantified = " ".join(f"({variable} Int)" for variable in read_from_outside + [bound_name])
        self.definitions.append(f"(assert (forall ({quantified}) (= (select {applied} {bound_name}) {printed(rewritten_body)})))")
        return parse(applied) if read_from_outside else applied


def mentions(expression, name):
    if isinstance(expression, str):
        return expression == name
    return any(mentions(item, name) for item in expression)


# ── writing and running the questions ───────────────────────────────────────

def question(facts, form, step_limit=STEP_LIMIT):
    header = f"(set-option :rlimit {step_limit})\n{DECLARATIONS}"
    if form == "lambda":
        return header + "\n".join(f"(assert {fact})" for fact in facts) + "\n(check-sat)\n"
    forall_form = ForallForm()
    rewritten_facts = [printed(forall_form.rewritten(parse(fact), [])) for fact in facts]
    return (header + "\n".join(forall_form.declarations) + "\n" + "\n".join(forall_form.definitions) + "\n"
            + "\n".join(f"(assert {fact})" for fact in rewritten_facts) + "\n(check-sat)\n")


def run(path):
    completed = subprocess.run(["z3", "-st", path], capture_output=True, text=True, timeout=120)
    output = completed.stdout
    answer = output.split("\n", 1)[0].strip()
    steps = re.search(r":rlimit-count\s+(\d+)", output)
    return answer, int(steps.group(1)) if steps else None


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    version = subprocess.run(["z3", "--version"], capture_output=True, text=True).stdout.strip()
    lines = [f"{version}, step limit {STEP_LIMIT}",
             "Each cell is the answer and the steps taken. 'unknown/unknown' is unknown at the limit and again at a",
             "hundred times the limit.", "",
             f"{'case':52} {'expected':8} {'lambda':>18} {'forall':>18}"]
    for index, (name, facts, expected) in enumerate(CASES, start=1):
        results = []
        for form in ("lambda", "forall"):
            folder = os.path.join(here, form)
            os.makedirs(folder, exist_ok=True)
            path = os.path.join(folder, f"case{index}.smt2")
            with open(path, "w") as file:
                file.write(f"; {name}: expected {expected}\n" + question(facts, form))
            answer, steps = run(path)
            if answer == "unknown":
                # asked again with a hundred times the limit, to tell a question the limit cut short from one Z3
                # cannot answer; the file is not kept
                larger = os.path.join(folder, f"case{index}-larger-limit.smt2")
                with open(larger, "w") as file:
                    file.write(question(facts, form, STEP_LIMIT * 100))
                answer_with_more, _ = run(larger)
                os.remove(larger)
                answer = f"{answer}/{answer_with_more}"
            results.append(f"{answer} {steps}")
        lines.append(f"{name:52} {expected:8} {results[0]:>18} {results[1]:>18}")
    report = "\n".join(lines) + "\n"
    with open(os.path.join(here, "results.txt"), "w") as file:
        file.write(report)
    print(report)


if __name__ == "__main__":
    main()
