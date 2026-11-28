# OQ241 — Several sessions work on Velle at once without stepping on each other

**Status:** opened 2026-11-28 from a chat with Dave about running two managing sessions at the same time. D1 to D9 decided and built.

**In plain terms:** Dave wants to work on several things at once. Today two sessions can edit the same directory, take the same question, and run the slow tests over each other. This question adds a small local build system: a script that hands out questions one holder at a time, keeps every session on its own branch, runs the slow tests one at a time, and remembers the last commit that passed.

**See:** `.claude/skills/implement/SKILL.md` §0 (the "being built" flag) and §6 (several OQs at once), which this replaces in part. `.claude/skills/oq/SKILL.md` §2 (opening an OQ), which changes under D3. Root `CLAUDE.md`, which gains the rule in D1.

---

## 1. What runs today

Three terms used below. A **worktree** is a second checkout of the repository in another directory, on its own branch. The **main checkout** is `/Users/daveclay/code/velle` itself, on `main`. The **slow tests** are the example tests: regenerating every module under `examples/*/output` and running the full suite (`implement` §2 and §3).

- **A session Dave starts himself builds in the main checkout.** `implement` §6 says each OQ gets a branch and a worktree only "when the session that manages the workers says more than one OQ is being built at the same time", and ends "Without that word from the managing session, §1 to §5 apply unchanged." §1 to §5 build on `main`. A second session, or a managing session with one OQ, therefore edits the main checkout. Dave saw this on 2026-11-28.
- **The flag is hand-written.** `implement` §0 has the session write "(being built since <date>)" on the OQ's line in `working-docs/QUESTIONS.md`, commit, and push. Two sessions can both read the line before either writes it.
- **Residue tags are handed out by one managing session.** §6 "Before the workers start" gives each worker two tags "above `next free`". Two managing sessions read the same `next free` and hand out the same tags.
- **`QUESTIONS.md` is edited on every branch.** §6 "Merging" has a conflict rule for it, for `working-docs/examples/survey/README.md`, and for a survey file number two branches both took.
- **The final step has one owner.** §6 "The final step" runs the slow tests once, on `main`, in the main checkout, "after the last branch has merged". With two managing sessions there are two last branches and one directory.
- **Nothing records which commit of `main` last passed.** §6 ends "Until that commit, `main` is not known to pass the example tests", and no file or ref says which commit that was.

## 2. What to decide

Roster of decisions:

- D1: every session works on its own branch and holds its OQ. Decided.
- D2: managing sessions stay, and two may run at once. Decided.
- D3: `QUESTIONS.md` is written only by the script. Decided.
- D4: the slow tests run one at a time and the last passing commit is recorded. Decided.
- D5: a failed slow run does not stop landing. Decided.
- D6: Dave can see which OQs are being worked, by whom, and which wait on him. Decided.
- D7: the survey README and the survey file numbers are handled like `QUESTIONS.md`. Decided.
- D8: a worker marks each work item done and commits as it finishes it, so a session that is cut off can be picked up. Decided.
- D9: the branches and worktrees left from earlier rounds are removed. Decided.

The script is called `work` below. Its commands are `start`, `land`, `test`, `status`, `open`, `reword`, `waiting`, `release`, `survey`, and `resume`. Each is defined in the decision that introduces it.

### D1. Every session that changes anything works on its own branch, and holds its OQ while it does · Decided 2026-11-28

Does every session that changes a file do so on a branch and worktree of its own, taken by checking out the OQ it works on?

Recommendation: yes. `work start oq<n>` creates branch `oq<n>` and the worktree `.claude/worktrees/oq<n>`, and fails when the branch exists. Git refuses to create a branch twice, so the branch is the lock and two sessions cannot both hold one OQ. `work land oq<n>` checks the branch is rebased on `main`, runs the tests that are not example tests, merges with one merge commit, pushes, and deletes the branch and worktree, which gives the OQ back. One `land` runs at a time. This holds for a design conversation as much as for a build, since both edit the OQ's file.

**If we do it**
- Pro: no session edits the main checkout, so two sessions cannot overwrite each other.
- Pro: taking an OQ is atomic. Today it is a line two sessions can both write.
- Con: a session on a branch reads an out-of-date copy of anything that changed on `main` since it started.
- Con: the branches left from earlier rounds read as held OQs and must be cleared first.

**If we don't**
- Pro: a single session keeps working in the main checkout with no extra step.
- Con: a second session collides with the first, as on 2026-11-28.

#### Proposed changes

- Root `CLAUDE.md`: a rule that no session edits the main checkout, and that work on an OQ begins with `work start`.
- `.claude/skills/implement/SKILL.md` §0: replaced by `work start oq<n>`.
- `.claude/skills/implement/SKILL.md` §6: the opening paragraph loses "Without that word from the managing session, §1 to §5 apply unchanged"; a build is always on a branch. "Merging" steps 1, 5, 6, and 7 become `work land oq<n>`.
- `.claude/skills/oq/SKILL.md`: a design conversation on an OQ starts with `work start` and edits the OQ's file only on that branch.

**Decided:** yes, 2026-11-28. Dave: "OQ's need a lock/checkout mechanism. every session that makes changes happens on its own branch."

### D2. Managing sessions stay, and two may run at once · Decided 2026-11-28

Does the managing session of `implement` §6 stay, with two of them able to run side by side?

Recommendation: yes. A managing session still briefs its workers and resolves the conflicts of its round. Two managing sessions do not talk to each other. They meet only through the script: `start` refuses an OQ the other holds, `land` runs one at a time, and the slow tests are shared (D4).

**If we do it**
- Pro: Dave talks to two sessions, each with the context of one effort, in place of one session holding both.
- Con: when workers under different managing sessions change the same compiler file, the second to land resolves the conflict without the first one's reasoning.

**If we don't**
- Pro: one session sees every conflict of the day.
- Con: that session's context fills with unrelated work, which is what Dave reported.

#### Proposed changes

- `.claude/skills/implement/SKILL.md` §6: says in so many words that more than one managing session may run, and that a managing session never edits code in the main checkout.

**Decided:** yes, 2026-11-28. Dave: "I definitely want to keep the managing session capability" and "I expect I'll run two".

### D3. `QUESTIONS.md` is written only by the script, on `main` · Decided 2026-11-28

Is `working-docs/QUESTIONS.md` a shared resource that no branch edits, written only by the script, on `main`, one write at a time?

Recommendation: yes. Each write is committed alone and pushed.

- `work open "<line>"` under a named section adds the line with the next free tag and raises `next free`. A question a build uncovers is real whether or not that build lands, so it goes straight to `main`.
- `work start oq<n>` writes the flag on the OQ's line: "(being built since <date>)" for a build, "(being discussed since <date>)" for a design conversation.
- `work land oq<n>` with the settled row removes the line and its flag and puts the row at the top of the settled table, in the merge commit.
- `work reword oq<n> "<line>"` replaces the line's text.
- `work land` refuses a branch whose changes touch `QUESTIONS.md`.

**If we do it**
- Pro: the file never conflicts, and two sessions never take the same tag.
- Pro: the flag is written by `start` and removed by `land`, so it cannot disagree with the branch.
- Con: a session on a branch must read the file from `main`, not from its own copy.
- Con: moving sections or rewriting many lines fits none of the commands and needs its own way in.

**If we don't**
- Pro: a session edits the file like any other.
- Con: every branch edits it, so every rebase meets it, and the conflict rule in `implement` §6 stays.

#### Proposed changes

- `.claude/skills/oq/SKILL.md` §2: steps 2 and 4 become `work open`. A session reads `QUESTIONS.md` from `main`.
- `.claude/skills/implement/SKILL.md` §4: the settled row is given to `work land`.
- `.claude/skills/implement/SKILL.md` §6: the `QUESTIONS.md` conflict rule and the handing out of residue tags are removed.
- `work`: a command that holds the file's lock while one session reorganises it on `main`.

**Decided:** yes, 2026-11-28. Dave: "QUESTIONS is a shared resource like the slow running tests and the OQs".

### D4. The slow tests run one at a time, and the last commit of `main` that passed is recorded · Decided 2026-11-28

Does the script own the slow tests: one run at a time, known to be running or not, with the last passing commit of `main` recorded?

Recommendation: yes. `work test` checks out one commit of `main` in a worktree of its own, regenerates the examples, and runs the full suite. While it runs, a lock directory inside the shared `.git` directory holds its process id, the commit, and the start time. A run asked for during a run is remembered, and the runner goes again when it finishes. On a pass it commits the regenerated output to `main` and moves a git ref (a named pointer to a commit) called `verified` to that commit. On a failure it records the failing tests and the merges since `verified`, which is the range `git bisect` searches. `work land` asks for a run after each merge.

**If we do it**
- Pro: the slow tests need no owner, so two managing sessions cannot run them over each other.
- Pro: `verified` answers "which commit of `main` last passed".
- Con: the regenerated output on `main` is committed only on a pass, so while runs fail it is older than the compiler there.

**If we don't**
- Pro: nothing to build.
- Con: each managing session runs the final step in the main checkout, and nothing says which commit passed.

#### Proposed changes

- `.claude/skills/implement/SKILL.md` §6 "The final step": replaced by `work test`, which no session has to own.
- `.claude/skills/implement/SKILL.md` §5: the checks that wait for the final step read `work status`.

**Decided:** yes, 2026-11-28. Dave: "the long-running tests need to be coordinated whether they're 'running' or not. need to track which sha on main was last successful test".

### D5. A failed slow run does not stop further landing · Decided 2026-11-28

Does a failed run of the slow tests stop `work land` until `main` passes again?

Recommendation: no. The failure shows in `work status`, and the merges since `verified` name the suspects. A fix lands like any other branch, and the next passing run moves `verified` past all of them.

**If landing stops**
- Pro: `main` gains no more merges while it fails, so the range to search stays short.
- Con: one failure leaves both managing sessions idle.

**If landing continues**
- Pro: unrelated work keeps moving.
- Con: the range since `verified` grows, and a later merge can hide behind an earlier failure.

**Decided:** no, it does not stop, 2026-11-28. Dave: "it should not".

### D6. Dave can see which OQs are being worked, by whom, and which wait on him · Decided 2026-11-28

Does Dave get one place that says which OQs are held, which session holds each, and which are waiting on a decision of his?

Recommendation: yes, in two places. The flag on the OQ's line in `QUESTIONS.md` (D3). And `work status`, run in any terminal without a session, which prints:

- the OQs waiting on Dave, first, each with what it waits for;
- every held OQ: build or discussion, since when, its worktree, the session's label, its number of commits, the time of the last one, and whether it has uncommitted changes, so a hold whose session has died can be spotted;
- the slow tests: running or not, on which commit, since when, whether another run is asked for, the last passing commit, and the merges since.

`work start` takes a short label from the session, such as "worker under the stores round". `work waiting oq<n> "<what for>"` marks an OQ as waiting on Dave. `work release oq<n>` removes the flag of a dead hold and keeps the branch.

**If we do it**
- Pro: Dave sees the whole day's work without asking a session.
- Con: "waiting" is true only when the session says so.

**If we don't**
- Pro: two fewer commands.
- Con: Dave reads the flags and cannot tell which session holds what, or what is blocked on him.

#### Proposed changes

- `work`: the `status`, `waiting`, and `release` commands, and the label on `start`.
- `.claude/skills/oq/SKILL.md` §4: a session that asks Dave for a decision runs `work waiting`.

**Decided:** yes, with the label and the waiting list, 2026-11-28. Dave: "I need a way to know which OQs are being worked", and of the label and the waiting list, "may as well add them in".

### D7. The survey README and the survey file numbers are handled like `QUESTIONS.md` · Decided 2026-11-28

Does the script also hand out survey file numbers and write the rows of `working-docs/examples/survey/README.md` on `main`?

Recommendation: yes. Both are in the conflict list of `implement` §6 "Merging" for the same reason as `QUESTIONS.md`: every branch that adds a survey file picks the next number and adds a README row. `work survey "<name>" "<README row>"` would take the next number, write the row on `main`, and print the file name to use on the branch. `work land` would remove the rows of survey files the branch moves or deletes.

**If we do it**
- Pro: the last two conflict rules for working documents leave `implement` §6. What remains is code and wiki pages.
- Con: a README row exists on `main` before the survey file does, until the branch lands. A branch that is abandoned leaves a row to remove.

**If we don't**
- Pro: the script stays smaller.
- Con: two branches can still take the same number, and the managing session still renumbers the later one by hand.

#### Proposed changes

- `work`: the `survey` command, and `land` removing README rows.
- `.claude/skills/implement/SKILL.md` §6: the survey README rule and the survey number rule are removed.
- `.claude/skills/oq/SKILL.md` §3: a survey file takes its number from `work survey`.

**Decided:** yes, 2026-11-28. Dave: "D7: yes".

### D8. A worker marks each work item done and commits as it finishes it · Decided 2026-11-28

Does a worker, on finishing a work item, change its `- [ ]` line in the OQ's file to `- [x]` and commit on its branch, so that a session cut off by a restart or a lost connection can be picked up where it stopped?

What runs today: neither skill says anything about it. `.claude/skills/implement/SKILL.md` mentions work items once, at line 121, and `.claude/skills/oq/SKILL.md` never mentions marking one done. No file under `working-docs/questions/` holds a `- [x]` line. A worker reads the items as a list and commits at the settling commit (`implement` §4). A worker that is cut off leaves uncommitted changes in its worktree and nothing that says how far it got.

Recommendation: yes.

- After each work item the worker marks the line `- [x]` and commits the item's changes with it, on the OQ's branch. The commit message names the item. The branch is pushed, so the record also survives the loss of the laptop.
- `work resume oq<n>` puts a new session in the existing worktree of a held OQ. It prints the items marked done, the first one not marked, and any uncommitted changes, which belong to the item that was under way. The new session reads those changes and either finishes the item or discards them.
- `work status` prints "3 of 9 items done" for each held OQ, read from the OQ's file on its branch.
- Under D3 the OQ's file is edited only on the OQ's branch, so the marks conflict with nothing. The file is deleted in the settling commit, so no `- [x]` line reaches `main` to be kept.

**If we do it**
- Pro: a cut-off build loses at most the item under way.
- Pro: Dave sees how far each build is from `work status`.
- Con: the branch holds commits in which the tests do not pass. The branch lands as one merge commit, so a `git bisect` over the merge commits is not affected.
- Con: an OQ that is only a line in `QUESTIONS.md` has no file and no items. Its record is the commits alone.

**If we don't**
- Pro: one commit per OQ on the branch, as today.
- Con: after a cut-off, the next session works out what was done by reading the uncommitted changes against the item list.

#### Proposed changes

- `.claude/skills/implement/SKILL.md` §1: after each work item, mark it `- [x]` and commit on the branch.
- `.claude/skills/implement/SKILL.md` §6: a managing session whose worker stopped starts a new worker with `work resume oq<n>`.
- `.claude/skills/oq/SKILL.md` §1: an OQ file's work-items section may hold `- [x]` lines while the OQ is being built.
- `work`: the `resume` command, and the item count in `status`.

**Decided:** yes, 2026-11-28. Dave: "D8: yes".

### D9. The branches and worktrees left from earlier rounds are removed · Decided 2026-11-28

Do I delete the 16 `oq*` branches left from earlier rounds, their 16 worktrees, and the worktree `final-step`?

What is there, on 2026-11-28, from `git branch --merged main`, `git worktree list`, and `git status` in each worktree:

- 16 branches: `oq179`, `oq185`, `oq188`, `oq199`, `oq200`, `oq203`, `oq204`, `oq207`, `oq208`, `oq209`, `oq210`, `oq212-oq213`, `oq214-d1`, `oq216-oq217`, `oq220`, `oq221`. Every one is merged into `main`, so no commit is lost by deleting it.
- 16 worktrees, one per branch: `.claude/worktrees/oq179` and 15 named `.claude/worktrees/agent-<letters>`. None has an uncommitted change.
- `.claude/worktrees/final-step`, on no branch, with no uncommitted change.
- Four worktrees under another session's scratch directory, `/private/tmp/claude-503/-Users-daveclay-code-velle/117dba8f-043c-4084-800f-d3b7565a8fb4/scratchpad/check/w1` to `w4`, each on no branch with 2 uncommitted files. They are not mine and I do not propose to touch them.

Recommendation: yes for the 16 branches, their worktrees, and `final-step`. `tools/work status` lists the 16 under "Branches of OQs nobody holds" until they go, and `tools/work start` refuses an OQ whose branch exists.

**If we do it**
- Pro: `status` shows only what is being worked.
- Con: the build directories inside those worktrees go with them. Nothing in them is checked in.

**If we don't**
- Pro: nothing is deleted.
- Con: the list of branches nobody holds stays 16 long.

**Decided:** yes, 2026-11-28. Dave: "D9: yes remove old branches". The 16 branches, their worktrees, and `final-step` were removed the same day, with 14 merged `worktree-agent-*` branches left by the same rounds. `worktree-agent-afd0837a488505a64` holds one commit that is not on `main` and was kept.

## 3. The build

Every decision is decided. Two things in this plan are mine and Dave has not ruled on them: the script is a shell script at `tools/work`, and it is tested by a shell script beside it.

The script, built first, since everything else names its commands:

1. `tools/work`, run from the main checkout so that every session runs the same copy. Its state is in git: the `oq<n>` branches, the `verified` ref, and lock directories inside the shared `.git` directory.
   - `start oq<n> "<label>"`, `resume oq<n>`, `land oq<n> "<settled row>"`, `release oq<n>` (D1, D6, D8).
   - `open "<line>"`, `reword oq<n> "<line>"`, and the command that holds the `QUESTIONS.md` lock for a reorganisation (D3).
   - `survey "<name>" "<README row>"` (D7).
   - `test`, with the `verified` ref and the remembered request (D4, D5).
   - `status` and `waiting oq<n> "<what for>"` (D6, D8).
2. `tools/work-test.sh`, which drives each command against a throwaway repository.

Then the rules that tell a session to use it:

3. Root `CLAUDE.md`: no session edits the main checkout, and work on an OQ begins with `work start` (D1).
4. `.claude/skills/implement/SKILL.md`: §0 becomes `work start`. §1 gains "mark the item `- [x]` and commit" after each work item. §4 gives the settled row to `work land`. §5 reads `work status`. §6 keeps the managing session, the worker's brief, and the conflict rule for code and wiki pages, and loses the flag, the residue tags, the three conflict rules for working documents, the merge steps that `land` runs, and the final step (D1 to D5, D7, D8).
5. `.claude/skills/oq/SKILL.md`: §1 admits `- [x]` lines while an OQ is being built. §2 opens an OQ with `work open` and reads `QUESTIONS.md` from `main`. §3 takes a survey number from `work survey`. §4 runs `work waiting` when it asks Dave for a decision (D1, D3, D6, D7, D8).

Last, since `start` refuses an OQ whose branch exists:

6. The `oq*` branches and the worktrees under `.claude/worktrees/` left from earlier rounds are listed for Dave and removed with his agreement.

This OQ is itself built the old way, on `main` by one session, because the script does not exist until it is built.

## 4. Work items

- [x] Write `tools/work` with `start`, `resume`, `land`, and `release` (D1, D6, D8).
- [x] Write `work open`, `work reword`, and the command that holds the `QUESTIONS.md` lock for a reorganisation (D3).
- [x] Write `work survey`, and have `work land` remove the README rows of survey files a branch moves or deletes (D7).
- [x] Write `work test` and the `verified` ref (D4, D5).
- [x] Write `work status`, with the item count of each held OQ, and `work waiting` (D6, D8).
- [x] Write `tools/work-test.sh`, one case per command, including two `start`s of one OQ, a `land` of a branch that touches `QUESTIONS.md`, and a `resume` of a worktree with uncommitted changes.
- [x] Add the rule to the root `CLAUDE.md` (D1).
- [x] Rewrite `.claude/skills/implement/SKILL.md` §0, §1, §4, §5, and §6 to the commands (D1 to D5, D7, D8).
- [x] Rewrite `.claude/skills/oq/SKILL.md` §1, §2, §3, and §4 to the commands (D1, D3, D6, D7, D8).
- [x] List the `oq*` branches and the worktrees under `.claude/worktrees/` with `git worktree list` and `git branch --merged main`, show Dave which are merged, and remove the ones he agrees to.
