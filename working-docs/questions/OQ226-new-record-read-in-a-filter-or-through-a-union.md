# OQ226 — Should `velle compare` and the diagrams stop saying a new record can move a condition that reads it inside a filter, or through a reference typed with a union or a shape others take with `is`?

**Status:** opened 2026-11-27 from building OQ222 (settled table of `working-docs/QUESTIONS.md`); investigated 2026-11-28 against commit 928ab8d, which holds OQ223. Needs no decision: D1, D2, D3 and D4 are decided. Build pending. All four wait on OQ248 (`working-docs/QUESTIONS.md`) being built first. Ten work items.

**In plain terms:** the report on a changed spec still says that approving a new greenhouse trial can make a peptide become validated. It cannot: a peptide is validated by a recorded result, each result already names its trial, and a brand-new trial is named by no result yet. The same false line appears when the reference can point at more than one kind of record. Both lines can go, but only after a separate defect is fixed, because today those same lines are the only place the report mentions a true cause: a request that arrives with its parts.

**See:** `examples/peptides/peptides.velle`, shape `GreenhouseValidated` (the filter case); `examples/gallery/gallery.velle`, the prohibition over `Comment` (the union case); `wiki/Normative/diagrams.md`, "A new record reached only through a reference" (the rule as documented today); `wiki/Guides/Comparing-specs.md` (what `velle compare` reports); Reference §6, "Inline part creation" (parts that arrive with an act); OQ248 in `working-docs/QUESTIONS.md` (the defect that must be fixed first); OQ222 and OQ223 in the settled table of `working-docs/QUESTIONS.md`.

---

## 1. What runs today

Three words are used throughout. A **condition** is the test after `where` in a refinement, the test a rule waits on, or the test of a `never`. Its **subject** is the shape it is written over. A **part** is a record that arrives inside an act's request and is created in the act's commit (Reference §6, "Inline part creation").

### The rule OQ222 built

A new record of shape S is not counted as able to move a condition when every read of a field of S is a path written at the top of the condition, starting at the subject and walking `one` references, none of them typed with a union or with a shape others take with `is` (`stepsThroughHeldReference` in `compiler/src/main/kotlin/velle/Model.kt`; the `CommitKind.Create` branch of `KindCatalog.touches` in `compiler/src/main/kotlin/velle/Kinds.kt`). The reason is that a record names the record it refers to when it is created or when a rule writes the reference, so a new record is named by no record that already exists.

That reason does not depend on where the path is written or how the reference is typed. OQ222 left the other forms alone only so that a mistake in the build could not hide a true cause.

### The two forms left at the old answer

**A read inside a filter.** In `examples/peptides/peptides.velle`, `shape GreenhouseValidated = Peptide where exists (GreenhouseResult where effective and trial.peptide == this)` reads `trial.peptide` on each GreenhouseResult. `velle compare` says ApproveGreenhouseTrial creating a GreenhouseTrial can make a Peptide become and stop being a GreenhouseValidated (`compiler/src/test/kotlin/velle/HeldReferenceResidueTest.kt`, "peptides - a new greenhouse trial is still said to move a peptide through GreenhouseValidated"). The small form is `Branch where exists (loans where member.name == "late")`, where a new Member is still listed (`compiler/src/test/kotlin/velle/ComparisonDirectionTest.kt`, "a new member is still a cause when the condition reads it inside a filter over another shape").

**A reference typed with a union or with a shape others take with `is`.**

- Union: `Comment where target is Post and target.title == "late"`, with `target: one Content` and `Content = Post or Photo`, still lists a new Post (`ComparisonDirectionTest`, "a new post is still a cause when the condition reads it through a reference typed with a union").
- Shape others take with `is`: `Fine where borrowing.member.name == "late"`, with `borrowing: one Borrowing` and `Loan` and `Rental` each taking `Borrowing`, still prints six lines, one that a Fine can become and one that it can stop being a FineOfLateMember for each of a new Loan, a new Rental, and a new Member. The Member lines stay because the walk stops at the first reference that is not typed with a plain shape (`HeldReferenceResidueTest`, "a new member and a new loan are still causes when a fine reaches them through a reference typed with a taken shape").

### What OQ223 changed for the second form

Nothing in what is reported. OQ223 made a name the condition counts or tests stand for the base shapes whose records it holds (`shapesConsulted` in `Kinds.kt`). The gallery and the two small specs above count or test no name; they read a field through a reference. What OQ223 does remove is one way an extension could go wrong: a condition that reads a Post through `target` and also counts `Content` by name now sees a new Post through the count, whatever is decided here.

### Finding 1. The gallery line is not produced by the rule at all

The question's line says the sequence diagram of `examples/gallery/gallery.velle` shows commitPost checking `never (Comment where target is Post and target.author == author)` (`HeldReferenceResidueTest`, "gallery - commitPost is still said to check the prohibition on commenting on one's own post"). That note is not decided by `KindCatalog.touches`. The sequence diagram lists a prohibition in a commit's frame whenever the prohibition reads any shape the frame creates or writes (`renderEnvelope` in `compiler/src/main/kotlin/velle/DiagramGen.kt`, the loop over `model.nevers`).

So OQ222 did not change this note even for plain shapes. With `act Member`, `act Loan { member: one Member }` and `never (Loan where member.name == "banned")`, the diagram of commitMember says no rules fire and still shows the check (`HeldReferenceResidueTest`, "the sequence diagram still shows a new member checking a prohibition over the loans of banned members"). Extending the rule to unions leaves the gallery note in place. D3 asks about the note.

### Finding 2. An act that arrives with its parts is a true cause, and these lines are the only place it shows

`velle compare` and the diagrams count a commit of an act as a new record of the act alone. The parts the act arrives with are not counted (`KindCatalog.causes` in `Kinds.kt`). The running system does count them. This is OQ248 (`working-docs/QUESTIONS.md`), opened from this investigation.

Because of it, each of the following is a case where the new record does move the condition of a record that already exists, and where the line this question proposes to remove is the only line that says so:

- **Filter.** `act Member { name: text } with loans`, `shape Loan { member: one Member, branch: one Branch }`, `Branch where exists (loans where member.name == "late")`. A Member named "late" arriving with a loan at an existing branch makes that Branch a BranchWithLateMember and runs the rule over it (`HeldReferenceResidueTest`, "a late member arriving with a loan at a branch runs the rule over branches with a late member"). The reports say "A new Member can now make a Branch become a BranchWithLateMember" and name no new Loan ("the new member read inside the filter is the only cause the reports give for that branch").
- **Union.** `act Post { title: text } with comments`, `shape Comment { target: one Content }`, `Comment where target is Post and target.title == "late"`. A Post titled "late" arriving with a comment runs the rule over comments on late posts ("a late post arriving with a comment runs the rule over comments on late posts"). The reports say "A new Post can now cause FlagComment to run" and name no new Comment ("the new post read through the reference typed with a union is the only cause the reports give for that rule").
- **Prohibition.** `act Member { name: text } with loans` and `never (Loan where member.name == "banned")`. A Member named "banned" arriving with a loan is refused, and the diagram lists the check only because the prohibition reads a field of Member ("a banned member arriving with a loan is refused, and the sequence diagram shows the check").

The same defect already made OQ222's build hide a true cause. With plain shapes and no filter, a Member named "late" arriving with a loan runs the rule over `Loan where member.name == "late"`, and since OQ222 the rule graph draws no edge from commitMember to that rule and `velle compare` does not say a new Member can cause it to run (`compiler/src/test/kotlin/velle/RecordsArrivingAsPartsTest.kt`, "a member arriving with a loan runs the rule over the loans of late members" and "the reports do not say a new member can cause the rule over the loans of late members to run"). That is recorded under OQ248, not here.

Apart from parts, no case was found in which a new record moves an existing record's condition through either form. A rule that creates a record and a second record naming it is listed twice, once per record it creates, so the second record's line stays (`ComparisonDirectionTest`, "a rule moving a loan to another member still moves it, and a rule making a member and a loan naming it moves no existing loan").

### Finding 3. The running system already answers the general question

When a commit creates a record, the running system reconsiders a condition only if the new record's shape is the condition's subject, or the condition counts or tests that shape by name or as a collection. It never reconsiders because the condition reads a field of the new record's shape (`ConditionWatcher.canChangeUnder` in `compiler/src/main/kotlin/velle/ConditionWatchers.kt`, the line over `footprint.created`). It sees parts, because what a commit created includes them, which is why every runtime test in Finding 2 passes. The reports use a wider test that also counts any field read, and OQ222 then carves one form out of it. D4 asks whether the reports should use the running system's test outright.

## 2. What to decide

The roster: D1 the filter, D2 the reference typed with a union or a shape others take with `is`, D3 the prohibitions the sequence diagram lists, D4 replacing the list of forms with the running system's test.

### D1. Stop counting a new record that a condition reads inside a filter through a `one` reference · Decided 2026-11-28

Should `velle compare`, the state-flow diagram, and the rule graph stop saying a new record can move a condition when the condition reads it inside a filter, through `one` references from the record the filter is testing or from the subject?

Recommendation: yes, built after OQ248 and not before. Built before, it hides the true cause in Finding 2.

`examples/peptides/peptides.velle`, the declarations the shape `GreenhouseValidated` reads, with fields it does not read left out:

```velle
act Peptide {                              -- a peptide, kept as a record
    code: text
    sequence: text
}

shape Trial {                              -- declared once, taken by both kinds of trial
    requestKey: text
    peptide: one Peptide                   -- each trial names its peptide when it is created
    pathogen: one Pathogen
}

shape GreenhouseTrial is Trial {           -- created only by the rule ApproveGreenhouseTrial
    greenhouse: one Greenhouse
}

shape GreenhouseResult {                   -- created only by the rule RecordGreenhouseResult
    trial: one GreenhouseTrial             -- each result names its trial when it is created
    efficacy: decimal
    effective: boolean
}

-- the compiler records: GreenhouseResult is tested by name, and three fields are read,
-- GreenhouseResult's effective, GreenhouseResult's trial, GreenhouseTrial's peptide
shape GreenhouseValidated = Peptide where
    exists (GreenhouseResult where effective and trial.peptide == this)
```

Today the read of GreenhouseTrial's `peptide` makes a new GreenhouseTrial a cause. Under D1 it is not, because the read walks `trial`, a `one` reference each existing GreenhouseResult already holds. A new GreenhouseResult stays a cause, because the condition tests GreenhouseResult by name.

The case that must keep its line, from `HeldReferenceResidueTest`:

```velle
act Branch { name: text }                  -- a branch, kept as a record

act Member { name: text } with loans       -- a member's loans arrive with the member, in one commit

shape Loan {                               -- never committed on its own: only as a part of a Member
    member: one Member                     -- filled in by Velle with the arriving member
    branch: one Branch                     -- supplied by the committer: a branch that already exists
}

-- the compiler records: Branch's loans is read as a collection of Loan, and Member's name is read
shape BranchWithLateMember = Branch where exists (loans where member.name == "late")
```

A new Member named "late" with one loan moves an existing Branch. Once OQ248 is built that commit is also counted as a new Loan, which the condition reads as a collection, so the cause is reported as it should be and the Member line is no longer needed.

**If we do it**
- Pro: the peptides report loses two false lines about ApproveGreenhouseTrial, and every spec with a filter that follows a reference loses the same pair.
- Pro: a product owner reading "can now make a Peptide become a GreenhouseValidated" finds only causes that can happen: a recorded result.
- Con: built before OQ248, the reports go silent on a true cause (Finding 2, the filter case). The order of the two builds is a hard requirement.
- Con: one more form the read analysis must recognise, with its own tests for the forms that stay.

**If we don't**
- Pro: no change, and the filter case in Finding 2 keeps its line while OQ248 is open.
- Con: the false lines stay in `examples/peptides/peptides.velle` and in every like spec.
- Con: the line that survives for the parts case names the wrong record. It says a new Member, and the record that moves the branch is the Loan.

#### Proposed changes

- `compiler/src/main/kotlin/velle/Model.kt`: `stepsThroughHeldReference` also marks a path written inside a filter of the condition when it starts at the record the filter is testing or at the subject. A path inside a derived field's formula keeps today's answer.
- `compiler/src/test/kotlin/velle/ComparisonDirectionTest.kt`: "a new member is still a cause when the condition reads it inside a filter over another shape" becomes a test that the Member line is gone and the Loan line stays.
- `compiler/src/test/kotlin/velle/HeldReferenceResidueTest.kt`: the peptides test becomes a test that the line is gone; "the new member read inside the filter is the only cause the reports give for that branch" becomes a test that a new Loan is named.
- `wiki/Normative/diagrams.md`, "A new record reached only through a reference": drop "or a filter over another shape" from the forms that still count.
- `examples/peptides/output/`: regenerated.

**Decided:** yes (Dave, 2026-11-28).

### D2. Stop counting a new record that a condition reads through a reference typed with a union or with a shape others take with `is` · Decided 2026-11-28

Should `velle compare`, the state-flow diagram, and the rule graph stop saying a new record can move a condition when the `one` reference the condition walks is typed with a union, or with a shape others take with `is`?

Recommendation: yes, built after OQ248 and not before, for the same reason as D1.

The union, from `ComparisonDirectionTest`:

```velle
act Post { title: text }                   -- a post, kept as a record

act Photo { caption: text }                -- a photo, kept as a record

shape Content = Post or Photo              -- a union: a record of it is a Post or a Photo

act Comment { target: one Content }        -- each comment names one post or photo when it is created

-- `target is Post` narrows target to Post for what follows it;
-- the compiler records two reads: Comment's target, and Post's title
shape CommentOnLatePost = Comment where target is Post and target.title == "late"
```

The shape others take with `is`, from `HeldReferenceResidueTest`:

```velle
act Member { name: text }                  -- a member, kept as a record

shape Borrowing { member: one Member }     -- declared once; it has no records of its own

act Loan is Borrowing { title: text }      -- a loan takes member from Borrowing

act Rental is Borrowing { item: text }     -- a rental takes member from Borrowing

act Fine { borrowing: one Borrowing }      -- each fine names one loan or rental when it is created

-- the compiler records: Fine's borrowing, member read on Loan and on Rental, and Member's name
shape FineOfLateMember = Fine where borrowing.member.name == "late"
```

Today the first says a new Post can make a Comment become a CommentOnLatePost, and the second prints six lines, about a new Loan, a new Rental, and a new Member. None can happen: no existing Comment names the new Post, no existing Fine names the new Loan or Rental, and no existing Loan or Rental names the new Member. Under D2 all of them go.

The case that must keep its line is a Post that arrives `with comments` (Finding 2, the union case). Once OQ248 is built that commit is counted as a new Comment, which is the subject, and the rule over comments is drawn from that.

**If we do it**
- Pro: every false line goes from the two specs above, and a reference to a union stops costing a spec lines a reference to a plain shape does not cost.
- Pro: since OQ199 a read through such a reference is recorded under the shapes a new record names, and since OQ223 a second read of the same shape by name is seen whatever this decides (both in the settled table of `working-docs/QUESTIONS.md`). Those were the two ways this form was known to go wrong.
- Con: built before OQ248, the reports go silent on a true cause (Finding 2, the union case).
- Con: it changes nothing in `examples/gallery/gallery.velle` by itself (Finding 1). The gallery line goes only with D3.

**If we don't**
- Pro: no change, and the union case in Finding 2 keeps its line while OQ248 is open.
- Con: the false lines stay, and the Member lines in the second spec stay although the reference that reaches Member is typed with a plain shape.

#### Proposed changes

- `compiler/src/main/kotlin/velle/Model.kt`: `stepsThroughHeldReference` no longer stops at a reference typed with a union or a shape others take with `is`, and `isPlainShape` is deleted.
- `compiler/src/test/kotlin/velle/ComparisonDirectionTest.kt`: "a new post is still a cause when the condition reads it through a reference typed with a union" becomes a test that the lines are gone.
- `compiler/src/test/kotlin/velle/HeldReferenceResidueTest.kt`: the test of the fine becomes a test that its six lines are gone; "the new post read through the reference typed with a union is the only cause the reports give for that rule" becomes a test that the rule is drawn from the new Comment.
- `wiki/Normative/diagrams.md`, "A new record reached only through a reference": drop "a reference typed with a union" from the forms that still count.

**Decided:** yes (Dave, 2026-11-28).

### D3. Stop listing a prohibition in a commit's frame of the sequence diagram when nothing the commit creates or writes can break it · Decided 2026-11-28

Should the sequence diagram list a prohibition under a commit only when a record the commit creates, or a field it writes, can move the prohibition's condition, by the same test the diagram already uses for rules?

Recommendation: yes, built after OQ248 and not before. Dave's answer to OQ222's D1 on 2026-11-27 named the sequence diagram, and the note was not changed by that build because it is produced by a different test (Finding 1).

`examples/gallery/gallery.velle`, the declarations the prohibition reads, with fields it does not read left out:

```velle
act Member { name: text }                  -- a member, kept as a record

shape Contribution { author: one Member }  -- declared once, taken by Post and Photo

act Post is Contribution { body: text }    -- a post names its author when it is created

act Photo is Contribution { caption: text }

shape Content = Post or Photo              -- a union: a record of it is a Post or a Photo

act Comment {                              -- a comment, kept as a record
    target: one Content                    -- names one post or photo when it is created
    author: one Member
    body: text
}

-- nobody comments on their own post; the compiler records three reads:
-- Comment's target, Post's author, Comment's author
never (Comment where target is Post and target.author == author)
```

Today the diagram of commitPost shows "transaction-end check" with this prohibition, because the prohibition reads a field of Post. No existing Comment names the new Post, so the commit cannot break it. The running system does not run the check either: a new Post is neither the prohibition's subject nor a shape it counts or tests (Finding 3; `compiler/src/main/kotlin/velle/Prohibitions.kt` asks `ConditionWatcher.canChangeUnder` before each check). The note describes neither what can happen nor what runs.

**If we do it**
- Pro: a frame lists the prohibitions the commit can break, and a reader of commitPost no longer looks for a way a new post could be an own-post comment.
- Pro: rules and prohibitions in one frame are chosen by one test. Today a frame can say no rules fire and still list a check over the same condition.
- Con: built before OQ248, the diagram drops a check that does refuse commits: a Member named "banned" arriving with a loan (Finding 2, the prohibition case).
- Con: for the gallery note to go, D2 must also be yes, since the reference is typed with a union.

**If we don't**
- Pro: no change, and the frame errs toward listing a check.
- Con: the gallery note stays, and OQ222's decision stays half built for the sequence diagram.
- Con: the diagram keeps two tests for one question, and they disagree.

#### Proposed changes

- `compiler/src/main/kotlin/velle/DiagramGen.kt`, `renderEnvelope`: a prohibition is listed when `KindCatalog.touches` holds for one of the frame's creations or writes, or when the prohibition's subject is a shape the frame creates.
- `compiler/src/test/kotlin/velle/HeldReferenceResidueTest.kt`: the gallery test and "the sequence diagram still shows a new member checking a prohibition over the loans of banned members" become tests that the note is gone; "a banned member arriving with a loan is refused, and the sequence diagram shows the check" stays as it is.
- `wiki/Normative/diagrams.md`, the sequence diagram section: say which prohibitions a frame lists.
- `examples/*/output/`: regenerated, every dropped note accounted for.

**Decided:** yes (Dave, 2026-11-28).

### D4. Use the running system's test for a new record in the reports, in place of the list of forms · Decided 2026-11-28

Should `velle compare` and the diagrams count a new record as able to move a condition only when its shape is the condition's subject, or the condition counts or tests that shape by name or as a collection, which is the test the running system uses, and never because the condition reads a field of that shape?

Recommendation: yes, after OQ248. It answers D1 and D2 as yes, and also covers the forms OQ222 left that this question does not name: a read through a derived field, and a refinement named inside the condition.

Three conditions over one pair of shapes, each the shape `LoanOfLateMember` of a spec of its own in `ComparisonDirectionTest`, gathered here under three names:

```velle
act Member { name: text }                  -- a member, kept as a record

act Loan {                                 -- a loan, kept as a record
    member: one Member                     -- each loan names its member when it is created
    memberName: text = member.name         -- a derived field: read from the member the loan names
}

shape LateMember = Member where name == "late"

-- read through a derived field: today a new Member is listed, and no existing loan names it
shape LoanOfLateMemberByField = Loan where memberName == "late"

-- a refinement named inside the condition: today a new Member is listed, for the same reason
shape LoanOfLateMemberByName = Loan where member is LateMember

-- Member tested by name as well: a new Member is a cause, today and under D4
shape LoanOfLateMemberOrAnyLate = Loan where member.name == "late" or exists (Member where name == "late")
```

Today each of the three says "A new Member can now make a Loan become a LoanOfLateMember" in its own spec (`ComparisonDirectionTest`, "a new member is still a cause when the condition reads it through a derived field", "a new member is still a cause when the condition names a refinement of the member", and "a new member is still a cause when the condition also reads members a second way"). Under D4 the first two do not, and the third still does.

**If we do it**
- Pro: one test in one place. The reports and the running system cannot disagree about a new record, and a wrong answer would show as a rule that does not run, which the runtime tests already guard.
- Pro: the bookkeeping OQ222 added is deleted: `readThroughHeldReference`, `readOtherwise`, `stepsThroughHeldReference` and `isPlainShape` in `Model.kt`. There is no list of forms to extend again.
- Pro: every remaining false "a new X can now" line of this kind goes, in every spec.
- Con: it gives up the caution Dave chose on 2026-11-27, that a mistake can only leave a false line. The safety then rests on the running system's test being right. Finding 2 shows the narrow rule did hide a true cause all the same, through what the reports count as created, not through how a field is read.
- Con: it must not be built before OQ248, for the same reason as D1 to D3.

**If we don't**
- Pro: each form is admitted one at a time, with a test of its own.
- Con: two tests for one question remain, in `Kinds.kt` and in `ConditionWatchers.kt`, and the false lines through a derived field and through a named refinement stay until someone opens a question for each.

#### Proposed changes

- `compiler/src/main/kotlin/velle/Kinds.kt`: the `CommitKind.Create` branch of `KindCatalog.touches` answers yes when the shape is one of the condition's subjects or is in `shapesConsulted`, and no longer reads `fields` or `collFields`.
- `compiler/src/main/kotlin/velle/Model.kt`: delete `readThroughHeldReference`, `readOtherwise`, `readOnlyThroughHeldReference`, `outsideConditionDepth`, `stepsThroughHeldReference` and `isPlainShape`.
- `compiler/src/test/kotlin/velle/ComparisonDirectionTest.kt`: the tests "a new member is still a cause when the condition reads it through a derived field" and "... names a refinement of the member" become tests that the line is gone; "... also reads members a second way" stays.
- `wiki/Normative/diagrams.md`, "A new record reached only through a reference": restated as the one test, with the list of forms removed.
- D1's and D2's changes to the tests and the examples apply as written; their changes to `stepsThroughHeldReference` do not.

**Decided:** yes (Dave, 2026-11-28).

## 3. The build

Nothing here is built until OQ248 is built: `velle compare` and the diagrams must first count the parts that arrive with an act as new records of the act's commit. The tests in `RecordsArrivingAsPartsTest` and the three part cases in `HeldReferenceResidueTest` say when that is done.

After that, in order, for whichever decisions are yes:

1. D4 if yes, or else D1 and D2: the change to `Kinds.kt` or to `Model.kt`, each test listed under the decision turned from holding today's answer to holding the new one.
2. D3: `renderEnvelope` in `DiagramGen.kt`.
3. Regenerate the examples and account for every changed line of output. The expected changes are the two ApproveGreenhouseTrial lines of `examples/peptides/peptides.velle` and the commitPost note of `examples/gallery/gallery.velle`.
4. `wiki/Normative/diagrams.md`.
5. The settled row.

## 4. Work items

- [ ] Wait for OQ248 to be built, and check that the three part cases in `HeldReferenceResidueTest` then name the new part as the cause.
- [ ] Pin, before any change, that a rule creating a Member and a Loan naming it at an existing Branch is listed as creating a Loan for `Branch where exists (loans where member.name == "late")` (`ComparisonDirectionTest`).
- [ ] Build D4 if decided yes: change the `CommitKind.Create` branch of `KindCatalog.touches` and delete the held-reference bookkeeping in `Model.kt`.
- [ ] Build D1 if decided yes and D4 no: mark a path inside a filter in `stepsThroughHeldReference`.
- [ ] Build D2 if decided yes and D4 no: stop `stepsThroughHeldReference` breaking at a union or a shape others take with `is`.
- [ ] Build D3 if decided yes: list a prohibition in a frame by `KindCatalog.touches` (`DiagramGen.kt`, `renderEnvelope`).
- [ ] Turn each test named under a decided decision from today's answer to the new one.
- [ ] Regenerate the examples' output and account for every change.
- [ ] Rewrite "A new record reached only through a reference" in `wiki/Normative/diagrams.md`, and check `wiki/Guides/Comparing-specs.md` for a line the change makes false.
- [ ] Make the settling commit.
