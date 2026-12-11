---
name: implement
description: How to build a change into Velle in a worktree, for a task Dave asked for or for a decided OQ, through to the merge. Use when Dave says to build something, or when every decision in an OQ is decided and the work is to implement it in the compiler, document it in the wiki, write or update the examples that exercise it, regenerate the examples' output, run the suite, and merge (for an OQ, with the settling commit that deletes the OQ file). Also use for any compiler change that needs the examples regenerated.
---

# Building a change

A change is built either as a task or as an OQ. A task is a change Dave
told a session to build, with no OQ (Dave, 2026-12-11: "if I tell you to
build something, build it"). The session takes the task with
`tools/work start <task> "<which session this is>"`, where `<task>` is a
short name of lower-case words joined by hyphens, such as
`fix-tick-message`. That command makes a branch and a worktree named for
the task and commits nothing on `main`. The session then follows §1 to §3
in the worktree, commits as it goes, and finishes with
`tools/work finish <task> -m "<what changed>"` ("Finishing a branch"). A
task has no OQ file, no work items, no flag in `QUESTIONS.md`, and no
settled row, so everything below about those applies only to an OQ.
`tools/work resume <task>` and `tools/work release <task>` work as they do
for an OQ.

A question that comes up during a task and needs Dave's decision is asked
in chat when Dave is in the conversation. When the task is with a worker,
or Dave wants to come back to the question, the session opens an OQ for the
question (the `oq` skill §2).

The `oq` skill covers opening, investigating, and deciding. This skill
starts when every decision in the file carries `· Decided` and ends with the
commit that deletes the file. The plan is the OQ file's build section, which
gathers each decision's "Proposed changes" list. Do not re-derive the plan
from the discussion; if the build section is missing or thin, write it from
the decisions first and show Dave where it is.

Directory rules load on their own when files are touched:
`compiler/CLAUDE.md`, `wiki/CLAUDE.md`, `examples/CLAUDE.md`.

## 0. Take the OQ before any work

Dave, 2026-11-27: "so I don't accidentally work one twice". Before the first
edit of a build, run `tools/work start oq<n> "<which session this is>"`
(root `CLAUDE.md`, "Several sessions at once"). It gives the OQ to this
session alone:

- An OQ held for a design conversation is taken over: the conversation is
  over once Dave has decided and said to build (Dave, 2026-12-06), and the
  flag changes from being discussed to being built.
- It creates the branch `oq<n>` and its worktree under `.claude/worktrees/`,
  or uses the ones the design conversation made with `tools/work worktree`,
  and prints the worktree's directory. Every edit and every commit of the
  build happens there, never in the main checkout, with one exception: the
  OQ's own file. It also prints the path of that file in the main checkout.
  The file is read and written there, never in the worktree's older copy,
  and `tools/work share oq<n>` commits it on `main` (Dave, 2026-12-04; the
  `oq` skill §1, "Who writes what").
- It writes the flag `(being built since <date>)` at the front of the OQ's
  line in `working-docs/QUESTIONS.md` on `main`, commits it as
  `OQ<n>: build started`, and pushes.
- It is refused when another session is building the OQ. Stop and tell
  Dave; do not start a second build.
- A build that is abandoned or handed back to Dave undecided is given back
  with `tools/work release oq<n>`, which removes the flag and keeps the
  branch. Tell Dave why.
- A build whose session was cut off is taken up with
  `tools/work resume oq<n>`, which prints the worktree, the path of the
  OQ's file, the work items marked done, the next one, and any uncommitted
  changes in the worktree. Those belong to
  the item that was under way: read them, then finish the item or discard
  them.

## 1. Order of work

1. **Code.** Compiler, stores, APIs, extensions. Hand-written callers under
   `main` migrate first, then generated output, then tests.
   Every Kotlin file follows root `CLAUDE.md`, "Kotlin code", and the rule
   below, "What a private val holds".
2. **Regenerate** every example's output (§2).
3. **Wiki.** The Reference page, `checks.md`, `evaluation.md`, `grammar.md`,
   `patterns.md`, `GLOSSARY.md`, the guides, as the build section lists. The
   result is phrased positively, with no design history and no OQ tag on any
   wiki page. Generated-Kotlin facts go in `wiki/Guides/Act-API.md` and
   `wiki/Guides/Read-API.md`, never in the Reference.
4. **Examples.** A new feature gets an example that exercises it under
   `examples/`, or an existing one grows. The survey examples under
   `working-docs/examples/survey/` that showed the gap leave that folder
   when the OQ settles (§4); list them now, with the home each one moves to.
5. **Tests.** A test pins each new check, each new runtime behaviour, and
   each bug the OQ found. Run the full suite (§3).
6. **Settle** (§4).

A build meets choices the OQ's decisions did not settle. When such a choice
about the validator is between rejecting a spec and accepting the spec, the
build rejects (Dave, 2026-12-07; root `CLAUDE.md`, "Judging a spec that
tests the validator"). A
test pins the rejection. When the build finds a rejected spec that has a
valid reading by a hypothetical author, the build opens an OQ that needs
Dave's decision (§6, "The OQs a build opens") and does not widen the
validator on the build's own judgment.

Every build is on its own branch (§0), so steps 2 and 5 are done as §6
says: a branch does not regenerate the examples, and `tools/work finish` runs
the tests. Read §6 before starting.

After each work item of the OQ's file, commit the item's changes in the
worktree, `git push -u origin oq<n>`, change the item's `- [ ]` to `- [x]`
in the OQ's file in the main checkout, and run `tools/work share oq<n>`,
which commits the mark on `main` (Dave, 2026-11-28 and 2026-12-04). The
commit message names the item. A session that is cut off then loses at most
the item under way, and `tools/work status` shows Dave how many items are
done.

### What a private val holds

Dave, 2026-12-06: `Map`, `Pair`, and `Triple` in a private val "hide what
they contain". A private val is never declared as one of them. This binds
every Kotlin file a build writes or changes, and the code the generator
emits.

- In place of a `Pair` or a `Triple`, write a data class whose name says
  what the value is and whose fields are named for what each one holds:
  `TakingInQuestion(val rule: String, val entered: String)`, never
  `Pair<String, String>`.
- Never tell two kinds of value apart by a marker text in a field. Write a
  sealed interface with one data class per kind.
- In place of a `Map`, write a class named for what it holds, whose
  functions say what goes in and what comes out. A key is a named type,
  never a bare `String` or `Int` that leaves the reader to work out what it
  identifies.
- The model is `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`:
  `KeptAnswers` holds each answer under its question, and each kind of
  question is a data class of its own (`RuleBodyQuestion`,
  `TakingInQuestion`, `PutRightQuestion`).

## 2. Regenerating the examples

Every module is regenerated by `tools/work test`, in a worktree of its own,
never by a build. What follows is for checking one module on a branch (§6)
and for reading a run that failed.

- Modules: `ls -d examples/*/output`. Do not trust a remembered list; a
  module is added with every use case.
- Every module at once: `./gradlew generate -q`, or one module with
  `./gradlew :examples:<m>:output:generate -q`. Each module's
  `generate` task runs on that module's main runtime classpath, so its main
  must compile first.
- When a runtime type the generated code names changes shape, the stale
  generated files break that compile and no module can regenerate. Run the
  generator on the compiler's classpath instead: `cd examples/<m>/output &&
  java -cp "$CP" velle.GenerateKt <args from its build.gradle.kts>`. The
  classpath must hold `compiler/build/classes/kotlin/main`, the kotlin-stdlib
  jar from `~/.gradle/caches`, and for every extension type library the spec
  uses both its classes and its resources directory, such as
  `extensions/finance/build/classes/kotlin/main` and
  `extensions/finance/build/resources/main`. Without the resources directory
  the registry does not find `META-INF/services/velle.ext.VelleType` and the
  spec fails with F1 "no registered type". In zsh split the args with
  `${=ARGS}`.
- Billing's main includes `examples/billing/output/src/main/kotlin/velle/app/BillingApp.kt`,
  which calls the generated surface. When the surface changes shape, move
  that file aside, regenerate, then restore and migrate it.
- `CodegenGoldenTest` in several modules compares the checked-in output to a
  fresh generation, so any change to generated text means regenerating every
  module.
- The survey examples are compiled by `working-docs/examples/survey/check.sh`
  against `compiler/build/libs/compiler.jar`. Rebuild that jar from
  committed source before reading its output, and never leave a jar built
  from uncommitted validator edits behind; it made the script contradict the
  survey README and the OQ (2026-11-10).

## 3. Running the suite

The full suite is run by `tools/work test`, one run at a time, after a
branch is merged. A session does not run it in its own worktree.

`./gradlew test --continue -q -PslowTests`. Without `-PslowTests` the
tests tagged `slow` are left out, as `tools/work finish` leaves them out
(`compiler/build.gradle.kts`). The suite has no expected
failures: every failing test is a failure to fix or to report. Name them by
parsing `**/build/test-results/test/*.xml` for `<testcase>` elements holding
a `<failure>`.

PostgreSQL tests (`stores/postgres`, the billing, enrollment, and gallery
flows) run through Testcontainers, need Docker, and are skipped without it.

Test-spec facts that cost a round each when forgotten: a spec with any `by`
or `visible to` must declare visibility on every readable shape or carry a
top-level `visible to anyone`, or V32 fires; a fixture record no act can
create is `sys.system.seed(shape, fields)`; inside a nested collection
`where` the act's own actor is `this.actor`; compiler tests run each body
inside `sys.scope { }`; `VelleSystem`'s clock starts at 2026-01-01T09:00Z unless
`startTime` is passed, so a date meant to be "yesterday" is written against that,
never against `LocalDate.now()`.

## 4. The settling commit

One commit on the branch, then `tools/work finish`. Every step that names
the OQ's file means the copy in the main checkout:

1. Write the row for the settled table, `| OQ<n> — <title> | <where it
   retired> |`: the decisions in brief and where each retired (Reference §N,
   `checks.md` V<n>, `patterns.md` heading, a test). Do not edit
   `QUESTIONS.md`. The row is given to `tools/work finish` (§6), which removes
   the OQ's line and puts the row at the top of the table.
2. Residue finds a home: `tools/work open --decision "<section>" "<the
   action, verb-first>"`, or the same with `--no-decision`, gives it a
   tagged line of its own on `main` that says whether it needs a decision
   from Dave (the `oq` skill §2 says which), and the line names the OQ that
   holds its context when one does. Every work item has a tag (Dave,
   2026-11-11). A build never edits the file of another OQ; that file
   belongs to whoever holds that OQ. An OQ opened this way that needs no
   decision is built next without asking (§6, "The OQs a build opens").
3. Every reference to the file is repointed. Grep repo-wide for the tag
   across `wiki/`, `working-docs/`, `compiler/`, `stores/`, `apis/`,
   `extensions/`, `examples/`, test names, comments, and KDoc. Pointers from
   code go to the wiki page or the code. A wiki page never points into
   `working-docs/questions/`. The generated files under `examples/*/output/`
   are grepped after `tools/work test` has regenerated them.
4. Every survey example of the OQ leaves `working-docs/examples/survey/`
   (below). `tools/work finish` removes the README row of each survey file
   the branch moved or deleted. A survey file that stays has its row
   rewritten with `tools/work survey --replace`.
5. The OQ file is deleted by `tools/work finish --settled`, in the merge
   commit. Do not delete it by hand, and never keep it for its reasoning;
   history is git.
6. Commit message: `OQ<n> settled: <what Velle can now say>`.

A settled OQ whose build is not merged stays on disk until that merge.
See the `oq` skill §6.

### Moving the survey examples

Nothing runs the survey folder: `check.sh` prints and asserts nothing. A
survey file is evidence while its OQ is open. Once the OQ settles, what the
file shows is pinned by the suite or the file is gone (Dave, 2026-11-22).
Each file of the settled OQ goes one of these ways, by what the compiler
does with it after the build:

- **The validator refuses it.** `git mv` it to
  `compiler/src/test/resources/diagnostics/<check>-<slug>.velle`, give it
  the opening `--` lines saying what it spells, and regenerate
  `wiki/Normative/diagnostics.md` (`compiler/CLAUDE.md`, "Diagnostics").
  The catalogue holds one file per message. When a spec there already draws
  the same message with only the names different, delete the survey file
  instead. A file that draws several messages is split into one file per
  message.
- **The parser refuses it.** The catalogue reads validator messages only.
  A compiler test asserts the syntax error's text, and the survey file is
  deleted.
- **It compiles.** This is the settled spelling, a workaround, or a guarded
  form. Its spelling must stand in a system under `examples/` or in the
  spec of a compiler test that asserts what it does. Add it there when it
  does not, then delete the survey file. A workaround the settled spelling
  replaced is deleted outright.
- **It still shows a gap.** It belongs to the OQ that received that gap as
  residue (item 2). The file stays, and its README line names that OQ.

Test comments and KDoc that cite a moved or deleted survey file are
repointed to its new home in the same commit. Code never cites
`working-docs/`.

## 5. Before reporting done

- `tools/work finish` accepted the branch. Until `tools/work status` shows the
  slow tests passed on a commit that holds the merge, the report says
  "built, examples not yet run", never "done".
- Once they have passed: every module is regenerated and its golden test
  green, and no failure of the suite is unnamed.
- Every wiki page touched read once as a Velle author who has never seen
  the language (`wiki/CLAUDE.md`).
- No tag of the settled OQ left anywhere but the settled table and test or
  comment citations of it.
- No survey example of the settled OQ left under
  `working-docs/examples/survey/`, and no line for one in its README.
- Every OQ the build opened that needs no decision is built or being built,
  and the report names each one that needs Dave's decision.

## 6. On the branch, finishing, and managing sessions

Dave, 2026-11-27 and 2026-11-28. Every OQ is built on its own branch in its
own worktree (§0), whether one session builds it or a managing session
gives it to a worker. The example tests are slow, so no branch runs them:
`tools/work test` runs them on `main`, one run at a time.

Builds run at the same time; each gets its own Gradle daemon, and none
waits for another. Never run `./gradlew --stop`: it stops every Gradle
daemon on the machine, and the other builds fail with it.

### On the branch

- Step 2 of §1 is skipped. Do not regenerate, and do not commit any
  generated file under `examples/*/output/`. A branch that leaves the
  generated files alone cannot conflict with another branch over them.
- The `.velle` specs under `examples/` and the hand-written files under
  `examples/*/output/` (the tests, and
  `examples/billing/output/src/main/kotlin/velle/app/BillingApp.kt`) are
  still written or migrated on the branch, as step 4 of §1 says. Their
  tests are not run there. `tools/work finish` compiles them: it regenerates
  every module in the worktree, compiles each module's main and test
  sources, discards the generated files, and refuses a branch they do not
  compile with, naming the file and line (Dave, 2026-12-06).
- To check the feature against one example, regenerate that one module in
  the worktree, run its tests, and discard the generated files before
  committing (`git checkout -- examples/<m>/output` for the tracked ones).
- Never change `working-docs/QUESTIONS.md` or
  `working-docs/examples/survey/README.md` on the branch. A question the
  build uncovers is opened with `tools/work open --decision` or
  `--no-decision`, which prints its tag. A
  new survey file takes its name from `tools/work survey`, which writes its
  README row. `tools/work finish` refuses a branch that changes either file.
- The OQ's file is not written on the branch. It is written in the main
  checkout and committed there by `tools/work share` (§0). The worktree's
  copy of it is older; leave it as it is.
- The settling commit (§4) is made on the branch.

### The OQs a build opens

Dave, 2026-11-28: "if it does not need a decision from me, it should just
proceed to fix the subsequent OQ". A build opens an OQ for its residue (§4,
item 2), for a question it uncovers, or for a failure of the slow tests.

- When the new OQ needs no decision, it is built without asking Dave. A
  session working alone finishes the branch it is on, then takes the new OQ
  with `tools/work start` and builds it the same way. A worker names the new
  OQ in its report, and the managing session starts a worker for it at once.
- This repeats: an OQ opened by that build which needs no decision is built
  next, until none is left.
- When the new OQ needs Dave's decision, nobody builds it. The decision is
  put in front of Dave in the main checkout, where he reads in IDEA, never
  left in a worktree or only in a report (Dave, 2026-12-06). The session
  takes the new OQ with `tools/work start oq<n> --discuss`, which makes no
  worktree, writes its file with the decision in the main checkout (the
  `oq` skill §4), and runs `tools/work waiting oq<n> "<the decision>"`,
  which commits the file and opens it in IDEA. The report to Dave names the
  OQ and says in one sentence what he is asked to decide.
- A question about the OQ being built is a decision section in that OQ's
  own file, in the main checkout, followed by `tools/work waiting` the same
  way.
- When another session already holds the new OQ, `tools/work start` refuses.
  Leave it to that session and say so in the report.

### Managing sessions

Everything in this section applies to a task as to an OQ. A task's worker
gets the task's worktree from `tools/work start <task>`, and its brief has
no OQ file in it.

A managing session gives several OQs to workers and merges what they build.
Dave may run more than one managing session at a time. They do not talk to
each other; `tools/work` keeps them apart. A managing session never edits
code in the main checkout.

A session becomes a managing session the moment it has a build and any
other OQ: Dave names several OQs to build at once, or the session is
building one and is given another to build or to talk about (Dave,
2026-11-28: "give both to workers"). From then on it builds none of them
itself. Every build it holds goes to a worker of its own, started in the
background, so that the session stays free to talk to Dave.

A design conversation never goes to a worker (Dave, 2026-12-06). The
session Dave is talking to investigates the OQ, writes its file in the main
checkout, and talks the decisions through with him, one conversation at a
time (the `oq` skill §1, "Who writes what"). When Dave has decided and says
to build, and then moves on to another OQ, the build goes to a worker and
the session takes the next conversation itself.

- Each worker is started as soon as its OQ is taken. No worker waits for
  another to finish, and the session does not finish one OQ before starting
  the worker for the next.
- An OQ the session had already begun is handed over too: commit what is
  done on its branch, and give the worker `tools/work resume oq<n>`.
- A worker that needs a decision from Dave changes no more code for that
  decision. The worker writes the decision into the OQ's file in the main
  checkout, runs `tools/work waiting`, which commits the file on `main` and
  opens it in IDEA, and reports. The code changed so far stays in the
  worktree, apart from the file. The managing session then points Dave at
  the file and the section, and the talk with Dave happens in the managing
  session.
- When one OQ must be built before another, because the second depends on
  what the first changes, say so to Dave in one sentence naming the files
  before starting either, and start the second when the first is merged.
  Two OQs that only change the same files are not a reason to wait: both
  start, and each brief names the other worker.
- A session whose only OQ is a build works it itself.

For each OQ it builds in its round the managing session runs
`tools/work start oq<n> "<the worker and the round>"`, then starts the
worker in the worktree that command printed. The worker is not given a
worktree of its own by any other means. Its brief holds:

- the worktree's directory, and that every edit and commit happens there,
  except the OQ's file;
- the path of the OQ's file in the main checkout, as `tools/work start`
  printed it, that the worker reads and writes the file there and never the
  worktree's copy, that it runs `tools/work share oq<n>` after each edit of
  it, and that it runs no `git` command of its own in the main checkout;
- the name of any other worker changing the same files, so that it keeps
  its change narrow;
- that it commits each work item as it goes and marks it done in the OQ's
  file (§1), and reports "built, examples not yet run".

A worker that stopped is replaced by a new one given
`tools/work resume oq<n>`. A worker that needs a decision from Dave runs
`tools/work waiting oq<n> "<what for>"`, so that `tools/work status` lists
it.

### Finishing a branch

The managing session finishes one branch at a time, in the order the workers
report. A session with no managing session finishes its own.

1. In the worktree, `git rebase main`. Resolve each conflict, one commit of
   the branch at a time: for code or a wiki page two branches both changed,
   keep what each OQ built; read both sides, never take one whole. Say in
   the report to Dave which file it was and what was kept.
   `GIT_EDITOR=true git rebase --continue` after each.
2. `tools/work finish oq<n> -m "<what Velle can now say>" --settled "| OQ<n>
   — <title> | <where it retired> |"`. It refuses a branch that is not
   rebased on `main`'s code, that has uncommitted changes, or that changes
   `QUESTIONS.md` or the survey README. It runs the tests of every module that is not an example and
   refuses a branch with a failure, naming the failing tests. It then
   regenerates the examples in the worktree and compiles them, running no
   example test, and refuses a branch they do not compile with. That adds
   about a minute and a quarter when little has changed. Then it
   merges the branch as one merge commit, `Merge OQ<n>: ...`, deletes the
   settled OQ's file, removes the
   OQ's line and flag, adds the settled row, pushes, deletes the branch and
   the worktree, and asks for the slow tests.
3. When it refuses, fix what it names on the branch and finish again.

A task finishes with `tools/work finish <task> -m "<what changed>"`. The
command runs the same checks and tests, merges the branch as
`Merge <task>: ...`, deletes the branch and the worktree, and asks for the
slow tests. A task takes no `--settled` row.

`finish` writes `main` without a checkout, so the main checkout may be on
any branch. When the main checkout is on `main`, `finish` brings the main
checkout up to date and leaves every uncommitted file there alone. The
command refuses a branch that changes a file with uncommitted changes in a
checkout of `main`, because those may be the files of Dave's investigation.
Ask Dave whether to commit them, then finish again.

A branch that changes only files under `working-docs/`, files under
`.claude/skills/`, or a `CLAUDE.md` in any directory finishes with no tests
run, and no slow run is asked for (Dave, 2026-11-28). A design conversation
finishes with no `--settled` row: its line stays and its flag goes. When the
conversation made no branch, `finish` merges nothing and only commits the
OQ's file and gives the OQ back.

### The slow tests

`tools/work test` regenerates every module (§2) and runs the full suite
(§3) at one commit of `main`, in the worktree `.claude/worktrees/slow-tests`.
`finish` starts it. A run asked for while one is going starts when that one
ends. No session owns it.

- On a pass it commits the regenerated output to `main` as
  `Examples regenerated after OQ<a>, OQ<b>` and moves the branch `verified`
  to that commit. `verified` is the last commit of `main` known to pass.
- On a failure `tools/work status` names the failing tests and the OQs
  merged since `verified`. Name the OQ that caused each failure;
  `git bisect` over the merge commits from `verified` to `main` finds it
  when the failure does not say. A failed run does not stop `finish` (Dave,
  2026-11-28).
- A fix that needs no decision is built without asking, as a task on its
  own branch. A fix that needs Dave's decision, or that nobody is building
  now, gets an OQ from `tools/work open` ("The OQs a build opens").
- After a pass, grep the generated files for the tag of every OQ merged
  since the pass before (§4, item 3).

Until `verified` holds a merge, `main` is not known to pass the example
tests with it.
