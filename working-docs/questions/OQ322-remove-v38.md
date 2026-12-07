# OQ322 — Does check V38 go, now that a rule a request sets off works within the prohibitions?

**Status:** opened 2026-12-06 from a review of older OQs in chat. Needs Dave's decision: D1 awaits him. Nothing is built.

**In plain terms:** A business rule can say "an account has at most one open flag." Today the compiler refuses a spec when two rules could each open a flag for the same account in one request, even though the running system would turn that request away. Since 2026-12-06 the compiler lets the running system turn away every other request of that kind, so this one check is now the odd one out.

**See:** `wiki/Normative/checks.md` V38, the check this OQ is about, and V10 and V41, the checks OQ311 changed; Reference §21, "What the compiler checks", which describes V38 to authors; `wiki/Normative/singular_references.md`, which mentions V38 beside the read of one record; `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`, the code of V38; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`, the tests of V38; OQ311 in the settled table of `working-docs/QUESTIONS.md`, the decision that a rule a request sets off works within the prohibitions; OQ279 and OQ280 in `working-docs/QUESTIONS.md`, two open questions about V38 that close with V38 if V38 goes.

---

## Labels used in this file

| Label | What the label names |
|---|---|
| D1 | The one decision of this file: whether check V38 is removed. |
| V10 | The check that judges a rule that assigns a field a prohibition reads. Since OQ311, V10 asks nothing of a rule that a request sets off. |
| V12 | The check that accepts a read of one record, such as `(OpenDelinquencyFlag for account)`, only when the spec declares a limit of one record. |
| V29 | The check that judges a rule on a schedule or behind `after commit` against the prohibitions. |
| V38 | The check that refuses rules a request sets off when the rules can create two records under a limit of one record. |
| V41 | The check that refuses a rule that can never fire without the transaction closing in a forbidden state. |

## 1. What runs today

A **limit of one record** is a prohibition that counts members of a refinement and forbids more than one, such as `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`. The limit is a constraint. The runtime reads the limit where every transaction closes, and turns away a transaction that would leave two. Check V12 relies on the limit to accept a read of one record.

Check V38 looks only at rules that a request sets off, and refuses a spec in two cases (`wiki/Normative/checks.md` V38).

- Two creating rules can be chosen for one record at one commit. Each rule tested `not exists OpenDelinquencyFlag for this` before the other ran, so each creates a flag.
- A rule that runs first can take a record into the condition of a second creating rule, which then creates a flag beside the first rule's flag.

In both cases the solver gives one record that the rules fire for. The compiler builds that record in a system of its own, fires the rules in both orders, and refuses the spec when the run leaves two records. The message ends "every request that sets off both is refused." The reason given in `checks.md` is that "the request that set them off is refused though its caller did nothing wrong."

The spec below is `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle`, with a comment added to each line.

```velle
act Account {                                   -- A stored account. Committing an Account is the request.
    balance: decimal                            -- The balance the rules below test.
}

shape Owing = Account where balance < 10        -- An account below 10 is owing.

rule OpenOwingEpisode                           -- Fires inside the request's transaction for an owing account with no open flag.
    when (Owing where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "owing" }   -- Creates one flag for the account.
}

shape DelinquencyFlag {                         -- A flag on an account.
    account: one Account
    note: text
}

shape DelinquencyResolution {                   -- A resolution closes a flag.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape Delinquent = Account where balance < 0    -- An account below 0 is delinquent, and also owing.
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this   -- A flag with no resolution is open.

rule OpenDelinquencyEpisode                     -- Fires inside the same transaction for a delinquent account with no open flag.
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }  -- Creates a second flag for an account below 0.
}

-- The limit of one open flag for an account. V12 relies on this prohibition, and the runtime
-- turns away a transaction that would leave two open flags.
never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

The compiler refuses this spec today with:

> [V38] rules 'OpenOwingEpisode' and 'OpenDelinquencyEpisode' can each create a 'DelinquencyFlag' for one Account at one commit, an Account with balance -1 for example, which leaves two and breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; every request that sets off both is refused. Make the two conditions exclusive, or create the 'DelinquencyFlag' in one rule

An account committed with a balance between 0 and 10 gets one flag, and the request is accepted. Only an account committed below 0 sets off both rules.

V38 has not changed since OQ276 built V38 on 2026-11-30. OQ311's file did not mention V38, so the build of OQ311 left V38 in place. `RulesKeepOneRecordLimitTest`, "no example spec draws the check", shows that no spec under `examples/` draws V38 today.

## 2. Why OQ311 bears on V38

OQ311 decided on 2026-12-06 what makes a spec valid.

- D1 of OQ311: a valid spec is one whose statements are consistent with each other. Dave: "rules operate with the 'protection' of prohibitions, not that rules need to meet prohibitions."
- D2 of OQ311: a rule that a request sets off is asked nothing. The runtime turns away the request that would leave a forbidden record (`checks.md` V10, first bullet).
- Section 3 of OQ311's file: under D1, one example of a firing that leaves a forbidden record "means nothing, because the prohibition handles that firing." A spec is wrong only when the conditions conflict for every value.
- D3 of OQ311: a rule that fires with nobody asking is still judged, because no caller is there to be told no, and the meeting point is "a business case that the product owner and the engineer have not discussed yet."

V38 asks rules that a request sets off to keep a prohibition, and fails the spec on one example record. In the spec of section 1, the two rules conflict with the limit only for an account below 0. For every other account both statements take effect. By D1 of OQ311 that is no contradiction, and by D2 the runtime turning the request away is the limit doing its job.

V29 is not touched. A creating rule on a schedule or behind `after commit` reads its condition again before its body runs, and V29 already judges that rule (`checks.md` V29, the paragraph on a limit of one record).

## 3. What to decide

### D1. Check V38 is removed

Is check V38 removed, so that the spec in section 1 compiles and the runtime turns away the request that would leave an account with two open flags?

Recommendation: yes. V38 is the one check left that asks a rule a request sets off to keep a prohibition, which D1 and D2 of OQ311 stopped asking of every other rule.

The one argument for keeping V38 is the difference in who is at fault. In the overdraft of OQ311, the caller asked for something the prohibition forbids. In the spec of section 1, the caller committed an ordinary account, and the spec's own two rules collided. That resembles D3 of OQ311: the spec tells the system to do two things that the spec also forbids together, for one kind of record, and nobody has said what should happen. If that difference matters, V38 stays, perhaps reworded as that kind of case.

**If we do it**

- Pro: one rule for every check. A rule that a request sets off works within the prohibitions, whether the prohibition is a limit of one record or any other constraint (OQ311 D1 and D2).
- Pro: the compiler stops failing a spec on one example record that the solver found and the compiler ran. OQ280 asked whether such an error may rest on a state no request can reach, and the question no longer arises.
- Pro: OQ279, the cases where V38 cannot answer and says nothing, closes with nothing to investigate.
- Pro: less code runs on every compile. `Replay.ofEntering` and `ConditionProver.canTakeARecordInto` are used by V38 alone.
- Con: an author whose rules collide under a limit of one learns of the collision only when a request is turned away at run time, with a rejection that names the prohibition. The compiler no longer names the two rules before the spec runs.
- Con: a spec whose two creating rules always fire together, so that every request that sets them off is turned away, is a contradiction under OQ311 D1. V41 says today that this case belongs to V38. Without V38, no check is known to refuse that spec until a test shows that V41 does.

**If we don't**

- Pro: an author hears about two rules that collide under a limit before the system runs, with the two rules named and the fix given.
- Con: V38 asks of one kind of constraint what OQ311 stopped asking of all the others. A product owner who writes "an account has at most one open flag" gets a different answer from one who writes "an account is never below zero", for the same kind of request.
- Con: OQ279 and OQ280 stay open.

The design principle in the root `CLAUDE.md` that this leans on: "A design in which a wrong state cannot be represented beats one in which it is checked." That principle argues for keeping V38, since V38 catches the collision at compile time. OQ311 D2 decided against that principle for every other rule a request sets off.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt` is deleted, with its call in `compiler/src/main/kotlin/velle/Validator.kt`.
- `Replay.ofEntering` in `compiler/src/main/kotlin/velle/translation/Replay.kt` and `canTakeARecordInto` in `ConditionProver.kt` and `RuleBodyQuestions.kt` are deleted when nothing else uses them.
- `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt` is rewritten to pin that the spec of section 1 compiles and that the runtime turns away the commit of an account below 0, naming the prohibition. The tests of what the solver answers about taking a record into a condition go with the code they test.
- The V38 parts of `SingularProofCreationGuardTest.kt` and `SiblingFiringsTest.kt` are changed to expect that the specs compile.
- The three files `compiler/src/test/resources/diagnostics/V38-*.velle` are deleted, and `wiki/Normative/diagnostics.md` is regenerated.
- A test pins what the compiler says of two creating rules with the same condition. If V41 does not refuse that spec, the build stops and the case is brought to Dave.
- `wiki/Normative/checks.md` loses V38, keeps the number unused, and V12 and V41 stop pointing at V38.
- Reference §21, "What the compiler checks", loses the paragraph "Rules that create two records where a prohibition allows one are rejected", and `wiki/Normative/singular_references.md` loses the sentence that points at V38.
- `wiki/Implementation/Calling-the-solver.md` and `wiki/Implementation/Translation-for-the-solver.md` lose their rows for the questions only V38 asked.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

## 4. Work items

- [ ] Get Dave's answer to D1.
