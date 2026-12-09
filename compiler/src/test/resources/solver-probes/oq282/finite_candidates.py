#!/usr/bin/env python3
"""
Probe for OQ282: the cases of lambda_vs_forall.py asked over a fixed number of candidate records per shape, with no
array, no lambda, and no forall.

Each shape has N candidate records, numbered apart: payments 101 to 100+N, refunds 201 to 200+N, approvals 301 to
300+N. A candidate is one of the records only when `present` holds of it. A lambda's variable names its shape: `p` a
payment, `r` a refund, `a` an approval. `count` of a lambda becomes the number of present candidates of its shape
that meet the lambda's condition, a sum of ones and zeros. What is left is a question over functions of the
candidates' numbers, which Z3 answers without quantifiers.

A "sat" answer is a real case: the candidates it uses are records that meet every fact. An "unsat" answer says only
that no case exists among N candidates of each shape. The last case needs more payments than N to hold, so its
"unsat" for small N is wrong, and shows the limit.

The script writes finite/n<N>/case<k>.smt2 beside it, runs each through the `z3` command line at the compiler's step
limit, and writes finite-results.txt.

Run from this folder:  python3 finite_candidates.py
"""
import os
import re
import subprocess

from lambda_vs_forall import CASES, DECLARATIONS, PAYMENTS_OF_THIS, STEP_LIMIT, differing_counts, parse, printed, run

CANDIDATE_COUNTS = [1, 2, 3, 5, 8]

SHAPE_OF_VARIABLE = {"p": 100, "r": 200, "a": 300}

EXTRA_CASES = [
    ("depth 1, needs more payments than candidates", [f"(> (count {PAYMENTS_OF_THIS}) 3)"], "sat"),
]


def substituted(expression, variable, value):
    if isinstance(expression, str):
        return value if expression == variable else expression
    if expression and expression[0] == "lambda" and expression[1][0][0] == variable:
        return expression
    return [substituted(item, variable, value) for item in expression]


def expanded(expression, candidates):
    """`count` of each lambda as a sum over the present candidates of the lambda's shape, innermost first."""
    if isinstance(expression, str):
        return expression
    if len(expression) == 2 and expression[0] == "count" and isinstance(expression[1], list) and expression[1][0] == "lambda":
        _, bound, body = expression[1]
        variable = bound[0][0]
        first_number = SHAPE_OF_VARIABLE[variable]
        terms = []
        for offset in range(1, candidates + 1):
            number = str(first_number + offset)
            condition = expanded(substituted(body, variable, number), candidates)
            terms.append(["ite", ["and", ["present", number], condition], "1", "0"])
        return terms[0] if len(terms) == 1 else ["+"] + terms
    return [expanded(item, candidates) for item in expression]


def question(facts, candidates):
    declarations = "\n".join(line for line in DECLARATIONS.strip().split("\n") if " count " not in line)
    lines = [f"(set-option :rlimit {STEP_LIMIT})", declarations, "(declare-fun present (Int) Bool)"]
    lines += [f"(assert {printed(expanded(parse(fact), candidates))})" for fact in facts]
    return "\n".join(lines) + "\n(check-sat)\n"


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    version = subprocess.run(["z3", "--version"], capture_output=True, text=True).stdout.strip()
    cases = CASES + EXTRA_CASES
    header = f"{'case':52} {'expected':8} " + " ".join(f"{'N=' + str(count):>14}" for count in CANDIDATE_COUNTS)
    lines = [f"{version}, step limit {STEP_LIMIT}", "Each cell is the answer and the steps taken, with N candidates of each shape.", "", header]
    for index, (name, facts, expected) in enumerate(cases, start=1):
        cells = []
        for candidates in CANDIDATE_COUNTS:
            folder = os.path.join(here, "finite", f"n{candidates}")
            os.makedirs(folder, exist_ok=True)
            path = os.path.join(folder, f"case{index}.smt2")
            with open(path, "w") as file:
                file.write(f"; {name}: expected {expected}, {candidates} candidates of each shape\n" + question(facts, candidates))
            answer, steps = run(path)
            cells.append(f"{answer} {steps}")
        lines.append(f"{name:52} {expected:8} " + " ".join(f"{cell:>14}" for cell in cells))
    report = "\n".join(lines) + "\n"
    with open(os.path.join(here, "finite-results.txt"), "w") as file:
        file.write(report)
    print(report)


if __name__ == "__main__":
    main()
