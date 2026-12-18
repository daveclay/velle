# The choices left in the Z3 parity work

**Status (2026-12-18): in progress.** This note waits for the project owner's choices. The hub of the discussion is notes/z3-parity.md, which holds the full record. This note repeats only what is needed to decide the four items that remain, and gives a recommendation for each.

All 12 steps of the plan are done. Every example under `examples/z3-parity/` that can never hold is now Contradictory, except `LowerOdd` and `RemOdd`, which stay unread on purpose. The guard question (`guardOf`) and the V38 question (`takesOwnRecordInto`) exist as typed APIs. On Velle's example specs, both agree with Velle and give no false alarm.

## 1. Body forms that the guard question does not follow yet (follow-up 8)

**What happens today.** The guard question asks whether a rule's body takes the rule's record out of the rule's condition. The V38 question asks whether a body can take the record into some other condition. Both questions read what the body writes. When a body uses one of the forms below, the questions cannot tell what the body writes, so they answer "could not tell". Velle turns that answer into a notice, not an error, so these cases never block a compile.

The forms that are not followed:

- A write through a link that may lead back to the record. In `partner.balance += 10`, the partner may be the record itself, so the write may change the field that the condition reads.
- A creation inside a `for` block.
- A delete of a record other than the rule's own record.
- A write whose left side goes through a filtered collection.
- A `then` inside a body.
- A constraint over a collection that the rule adds to.

**How much this matters.** No ported test needs these forms. No rule in Velle's example specs that V2 or V38 asks about uses them either. In a wider sweep of about 3,200 questions over Velle's example specs, about 60 answers are "could not tell" where Velle proves "cannot". So these forms leave about 60 notices that Velle would not give.

**The choice.** The forms could be added to the guard question and the V38 question only, one form per commit. That part changes no finding in the refusal checks, because the refusal checks do not use those two questions. A second, separate choice is whether the refusal checks should also follow the forms. That half is riskier, because the refusal checks would see more of each body and could report new findings, and a new finding may be a false alarm.

**Recommendation.** Add the forms to the two questions, one commit per form, and measure how many of the 60 answers each form settles. Leave the refusal checks for a later decision, after the numbers are in.

## 2. A created record whose field is a conditional record (follow-up 7)

**What happens today.** Suppose a rule's body creates a record with a field such as `if note == "x" then this else none`. The created record then points back to the rule's own record in one case and to nothing in the other. The tableau cannot read a conditional value that is a record, so the guard question answers "could not tell". Velle answers "not guarded" and gives an example. Test 8 of Velle's GuardProofTest is the only known case, and no example spec has the form.

**The choice.** A fix would teach the tableau to split such a field into its two cases, as the tableau already does for conditional numbers and texts. The fix needs its own design, because a record value can lead on to other fields.

**Recommendation.** Leave this for later. The current answer is safe, because "could not tell" becomes a notice. The only cost is one ported test that answers less than Velle.

## 3. Explaining an `or` that a spec writes (the rest of follow-up 5)

**What happens today.** When a condition can never hold, the checker explains why with a sentence. If the condition contains an `or`, the tableau closes each case of the `or` on its own, but the sentence names only the case that closed last. For example, the condition `quantity > 5 and (quantity < 2 or quantity < 3)` is explained as "quantity > 5 and quantity < 3 cannot hold together". That sentence is true, but the sentence leaves out `quantity < 2`.

The background facts already got the full treatment. `NegProduct`, `WeeksOdd`, and `SquareNeg` now name every part that the explanation rests on.

**The choice.** A general fix would gather the reasons from every case. The wording is the hard part, for example: "quantity > 5 clashes with each case: quantity < 2, and quantity < 3". Some cases close without a short list of reasons, and then the combined sentence would have to give up, or fall back to the current form. A fix would change many explanations across the example specs at once, so the new wording needs your judgment before the code is written.

**Recommendation.** Decide whether the current sentences mislead in practice. If they do, I will write three or four candidate wordings against real explanations from the example specs, for you to pick from before any code changes.

## 4. Does the tie between `today` and `now` assume UTC? (open question 2)

**What happens today.** The tableau assumes that `today <= now < today + 1 day`, that is, that `now` falls on the date `today`. Z3, in Velle, assumes less: `today` may be the date of `now` in any zone within 18 hours of UTC.

**What Velle's runtime does.** A reading of Velle's code on 2026-12-18 found that Velle reads dates in "the zone the system runs in". The extension functions take that zone from the system's context. The billing example sets the zone to UTC. The Spring starter reads a schedule's zone from configuration, or falls back to the server's own zone. So a deployed system may run in a zone that is not UTC.

**Why the difference seldom shows.** Velle refuses a direct comparison of a date with a date-time, so no spec that was tried shows a difference between the two readings. The tie matters only when a condition relates `today` and `now` through some other path.

**The choice.** There are two readings:

- The tie holds in the system's own zone. Then the tie is right in every zone, as long as `today` and the date of `now` are both read in that zone. The tableau keeps the tie as it is, and the README says that the tie is read in the system's zone.
- The tie must hold whatever the zone is, as Z3 assumes. Then the tableau must widen the tie to `today - 18 hours <= now < today + 1 day + 18 hours`. The wider tie is weaker, and some conditions that are Contradictory today would become NoClashFound.

**Recommendation.** Keep the tie, and state in the README that `today` is the date of `now` in the system's zone. That matches what Velle's runtime does. The question for you is whether Velle promises that `today` and the date of `now` always use the same zone.
