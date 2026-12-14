---
name: oq
description: How to work with working-docs/QUESTIONS.md and the OQ files under working-docs/questions/. Use whenever a task opens, edits, asks Dave about, settles, builds, or deletes an open question (OQ), adds or re-homes a `- [ ]` work item of an OQ, or touches the settled table. Load before editing any of those files. A chat investigation or a change Dave asks for needs no OQ (root CLAUDE.md, "Several sessions at once").
---

# Open questions (OQ) and QUESTIONS.md

An OQ is an issue: something that needs investigation, documentation, or
a decision from Dave, and that Dave wants to come back to (Dave,
2026-12-11). Most work needs no OQ. A chat investigation needs none, and
neither does a change Dave tells a session to build, which goes into a
worktree as a task (root `CLAUDE.md`, "Several sessions at once"). Open an
OQ when Dave asks for one, when a decision is left for later, or when a
session finds work that nobody is doing now and that would otherwise be
lost. The tag lets Dave name the issue (Dave, 2026-11-11).

`working-docs/QUESTIONS.md` is the directory: one line per OQ and nothing
else. An OQ whose context fits in its line is only that line; a file is not
required (Dave, 2026-11-11). An OQ with more has a file, which holds
everything about it: the discussion, the decisions, and its `- [ ]` work
items. A work item is one action, verb-first, one line; it is a `- [ ]`
line in the file of the OQ that holds its context, or an OQ of its own.
A `- [ ]` line never stands in `QUESTIONS.md`. Everything below follows
from that and from corrections Dave has given; each rule names the
correction so the reason is not lost.

This skill covers the first four phases of a piece of Velle work: pick or
open an OQ (§2), investigate it (§3), decide it with Dave, one decision at a
time (§4), and write the implementation plan (§6). The `implement` skill takes
over from there. The writing rules for everything shown to Dave are in the
root `CLAUDE.md` under "Writing for Dave"; the design principles that decide
a question by default are under "Design principles" there.

Every line of `QUESTIONS.md` and every paragraph of an OQ file is prose for
Dave to read, and is written by these rules from that section (Dave,
2026-12-06):

- Complete, grammatical sentences. Never drop an article (a, an, the) or a
  linking verb (is, are, was) to save space.
- Plain, everyday verbs. When a technical term is required, say what the
  thing does in concrete terms instead of stacking nouns together: "the
  check that runs before a record is stored", never "the pre-commit
  validation pass".
- Short sentences mixed with medium ones, so that a paragraph does not read
  like a list of bullet points with the bullets removed.
- No pronoun "it". Name the thing that the pronoun would stand for: "the
  compiler rejects the file", never "it rejects it".
- Two passes. Collect the facts of an investigation in rough form first,
  outside the file. Then write the file as an explanation for a smart
  colleague who has not looked at this code. Only the second version goes
  into the file or the chat message.

## 1. The files

`working-docs/` holds `QUESTIONS.md`, `questions/`, and `examples/`, and
anything else Dave or a session puts there, such as the documents and probe
files of a chat investigation (Dave, 2026-12-11). The investigation of an
OQ is part of the OQ's file and dies with the file.

### Who writes what

Dave runs several sessions at once (root `CLAUDE.md`, "Several sessions at
once"; Dave, 2026-11-28).

- `working-docs/QUESTIONS.md` is written only by `tools/work`, on `main`:
  `open` adds a line that says whether the OQ needs a decision from Dave,
  `reword` replaces a line's text, `start` and `finish`
  write and remove the flag, and `finish` moves a settled OQ to the table.
  Never edit it by hand, on `main` or on a branch. A change that fits none
  of those, such as moving a section, is made between
  `tools/work reorganise begin` and `tools/work reorganise done`. Read the
  file as `main` holds it, with `git show main:working-docs/QUESTIONS.md`;
  a branch's copy may be out of date, and the main checkout may be on
  another branch.
- An OQ's file is written in the main checkout,
  `/Users/daveclay/code/velle/working-docs/questions/OQ<n>-<slug>.md`, and
  never on the OQ's branch (Dave, 2026-12-04: "I need the OQ files in my
  current branch, not on the separate worktrees. Otherwise I can't find
  them"). Dave reads every file there, whatever branch the main checkout is
  on. `tools/work share` commits the file on `main`.
- An OQ has no branch and no worktree while only its file is written (Dave,
  2026-12-06: "the OQ file is first created on `main`, committed, then when
  any code needs to be modified, start the worktree"). Opening, writing the
  file, investigating by reading, and deciding with Dave all happen in the
  main checkout. Survey files, probe tests, and code are written in the OQ's
  worktree, which is made when the first of them is needed:
  `tools/work worktree oq<n>` during a design conversation, and
  `tools/work start oq<n> "<which session this is>"` for the build. Once a
  worktree exists, the worktree holds an older copy of the OQ's file; never
  edit or read that copy.
- Whenever an OQ has a file, its line in `QUESTIONS.md` on `main` links to
  it (Dave, 2026-11-28). The session that writes a file runs
  `tools/work share oq<n>` at once, and again after each later edit that
  Dave is to read. It commits the file as it stands in the main checkout,
  writes the line in its linked form, and leaves the OQ held. Sessions take
  turns: one `share` at a time writes `QUESTIONS.md`, and a second waits
  for the first. A session never runs `git add` or `git commit` in the main
  checkout itself. `tools/work waiting` and `tools/work finish` commit the
  file the same way. `share` also merges the branch into `main` when the
  branch changes nothing but working documents, so the survey files of an
  investigation are on `main` beside the file that cites them. A branch
  that holds code is merged only by `finish`.
- An OQ's file is edited only by the session that holds the OQ, and by
  Dave. `tools/work start oq<n> --discuss "<which session this is>"` takes
  the OQ for a design conversation and prints the path of the file in the
  main checkout. It makes no branch and no worktree.
  `tools/work finish oq<n> -m "<where it stands now>"` commits the file and
  gives the OQ back; follow it with `tools/work reword` when the status in
  the line has changed. When Dave leaves an OQ to work on another and means
  to come back, the OQ stays held, and `tools/work share oq<n>` commits the
  file as it stands.
- The session Dave is talking to works a design conversation itself:
  the session investigates, writes the OQ's file in the main checkout, and
  talks the decisions through with Dave. A design conversation is never
  given to a worker (Dave, 2026-12-06: "I'm actively conversing with claude
  to investigate the OQ one-at-a-time"). The session works one conversation
  at a time. When Dave leaves an OQ to talk about another, the session
  shares the first OQ's file, keeps the OQ held, and takes the next one with
  `tools/work start oq<n> --discuss`.
- Only builds go to workers. A session that is building an OQ and is given
  another OQ, to build or to talk about, gives the build to a worker
  started in the background in that OQ's worktree, and stays free to talk
  to Dave (Dave, 2026-11-28; the `implement` skill §6, "Managing
  sessions"). Each worker writes its OQ's file in the main checkout, as
  above.

### QUESTIONS.md, the directory

- Opening paragraphs state the rules and the next free tag
  (`next free: OQ<n>`). `tools/work open` raises the number.
- Sections are the part of Velle an OQ changes (Calibration, Prohibitions,
  Validator proofs, Expressions, Acts, Serialization domains, Describing
  and comparing a spec, Compiler messages, Spec generation, Reads, Serving,
  Velle UI, Runtime, Deletion, Larger language questions, Examples and
  docs). File an OQ by what it changes, never by where it was found.
  Residue goes to the section of what it changes, which is often not the
  section of the OQ it came from: what `velle describe`, `velle compare`,
  or a diagram says goes under "Describing and comparing a spec", and what
  a message says or how many print goes under "Compiler messages" (Dave,
  2026-11-27).
- An OQ line with a file: `- **[OQ<n>](questions/OQ<n>-<slug>.md)** — <the
  question in plain words> · <status: opened when, from where, what awaits
  whom; how many work items the file holds, when it holds any>`.
- An OQ line without a file: `- **OQ<n>** — <the action, verb-first, with
  its whole context in the line>`. This is a work item that fits under no
  existing OQ. It needs a number so Dave can reference it, not a file
  (Dave, 2026-11-11: "it is not required to make the actual OQ file if
  it's just one line, it just needs an OQ number"). When its context
  outgrows the line, write the file and turn the line into the linked form;
  the tag does not change.
- Every line opened since 2026-11-28 begins, after the dash and the flag,
  with one of two sentences: "Needs Dave's decision." or "Needs no
  decision." (Dave, 2026-11-28: "it should clearly indicate whether it needs
  a decision from me"). `tools/work open` writes the sentence (§2), and
  `tools/work reword` refuses a new text that drops it. A line opened before
  that date gains the sentence the next time it is reworded.
- No `- [ ]` line, ever. A work item with context lives in its OQ's file
  (Dave, 2026-11-11: "QUESTIONS.md is a directory, the OQ contains the
  details, work items, etc."). Before 2026-11-11 a work item could stand
  here untagged; those were each given a tag (OQ81 through OQ118) on that
  date.
- The settled table at the bottom: `| OQ<n> — <title> | <where it retired>
  |`. New rows go at the top of the table.

### An OQ file, `questions/OQ<n>-<slug>.md`

Header: three paragraphs, each on its own with a blank line between,
then a `---` rule.

```
# OQ<n> — <the question in plain words>

**Status:** opened <date> from <where it surfaced>. <Where it stands: not designed; D1 and D2 await Dave; settled, build pending; and so on.>

**In plain terms:** one or two sentences a product owner could read, zero jargon.

**See:** <Reference §N, wiki pages, example files, related OQs, each with a few words saying why>

---
```

Rules for the header (Dave, 2026-11-11):

- Status, In plain terms, and See are three separate paragraphs. Never
  stack them as consecutive lines of one paragraph.
- Status says in so many words whether the OQ needs a decision from Dave:
  "needs Dave's decision: D1 and D2 await him", or "needs no decision".
- Status says where the question stands and nothing more. It does not
  restate what any decision decided; that lives in the decision's own
  `### D<n>.` section and nowhere else in the file. "D1 and D3 settled, D2
  awaits Dave" is status. "D1: the compiler refuses a comparison between
  differing kinds" in the status line is a duplicate, and when Dave reverses
  a decision one of the two copies goes stale.
- The same holds for any opening or summary section above the decisions:
  it points at the decision sections, it does not repeat them.

Below the rule, numbered sections `## 1.`, `## 2.` ... Typical shape:

1. What runs today, checked against HEAD, with the example files that show it.
2. What to decide: one decision section per decision, in the shape below.
3. The build, once decided: the files and docs that change.
4. Work items: the file's `- [ ]` lines, one action each, verb-first. This
   is the only place a work item lives (Dave, 2026-11-11). An OQ opened
   from a single work item has at least this section; a decision it needs
   is still a `### D<n>.` section with an explicit question. While the OQ
   is being built, a finished item reads `- [x]`, marked in the commit that
   finished it (Dave, 2026-11-28; the `implement` skill §1).

A decision section (Dave, 2026-11-11):

```
### D<n>. <the decision in one sentence>

<The decision text: the question put to Dave, phrased as a question he
answers, then the recommendation, the pros and cons of doing it and of
not doing it as short lists, the full-context Velle. Written once, when the decision is proposed, and not
rewritten when it is answered.>

#### Proposed changes

- <one change per line: what the compiler stops accepting or starts
  accepting, what a page of the wiki gains or loses, what an example is
  rewritten to, each naming the file>

**Decided:** <Dave's answer in one sentence, with the date>. <His reasoning,
and any reversal with its date.>
```

- The header of a decided section ends with `· Decided <date>`, so a scan of
  the headers shows which decisions are open:
  `### D2. Whether Velle joins two texts · Decided 2026-11-11`. An open
  decision's header has no suffix.
- The decision text and the decision notes are two separate parts. The text
  above the `**Decided:**` paragraph is what was asked; the paragraph is what
  Dave answered and why. Do not fold his answer into the proposal, and do not
  rewrite the proposal to match the answer.
- A reversal is a second sentence in the `**Decided:**` paragraph with its
  date, not an edit of the first.
- When the decision proposes changes, they are listed under their own
  `#### Proposed changes` heading inside the decision, between the decision
  text and the `**Decided:**` paragraph, one change per line. The decision
  text argues; the list says what changes, by file. A decision that changes
  nothing, such as one that keeps today's behaviour, has no such list. The
  file's build section (§"The build") gathers the lists of every decided
  decision; it does not restate them in different words.

Decision sections stand in the file in the order of their numbers, D1 first.
A decision added later takes the next number and goes last, or goes where it
belongs with every later decision renumbered in the same edit; it is never
slotted in out of order (Dave, 2026-11-24, OQ170: "I really hate that the
Decisions aren't in order").

Decision numbers inside an OQ may be reused or renumbered; leave no pointer
behind for a decision merged into another of the same file (Dave,
2026-11-22: "I do not care if decision numbers are re-used in the OQ").
Renumber every mention in the file in the same edit. A decision moved to
another OQ keeps a one-line pointer in place.

## 2. Opening an OQ

1. **Check for an existing OQ first.** Grep `QUESTIONS.md` and
   `questions/` for the topic. Do not open an OQ when a relevant one exists
   (Dave, 2026-10-14). Residue from a settled OQ is a tagged line of its
   own, naming the OQ that holds its context when one does, since nobody is
   doing that work now and a session never edits the file of an OQ it does
   not hold. A new tag for residue is the rule, not something to ask
   about.
2. `tools/work open --decision "<words of the section heading>" "<the
   question in plain words, or the action verb-first, with its status>"`,
   or the same with `--no-decision`. It is refused without one of the two.
   It adds the line under that section with the next free tag, writes
   "Needs Dave's decision." or "Needs no decision." at the front of the
   line, raises `next free`, and prints the tag. Tags are never reused or
   renumbered. Gaps mean settled.

   An OQ needs no decision when the wiki, a decided OQ, or a rule Dave has
   stated already says what the right result is, and the work only makes
   the code, a message, a document, or a test match it. It needs Dave's
   decision when it changes what the language accepts or means, changes
   what a product owner reads or writes, or has more than one reasonable
   result with different costs for Velle. When unsure, it needs his
   decision. When an OQ opened as needing none turns out to need one, stop,
   write the decision into its file (§4), reword the line to begin "Needs
   Dave's decision.", and run `tools/work waiting`.
3. A one-line OQ has no file and is now open. When the context does not fit
   in one line, take the OQ with `tools/work start oq<n> --discuss "<which
   session this is>"` and write the file, with the header above, in the
   main checkout, at the path that command prints; "In plain terms" is
   mandatory in a file. `- [ ]` items go in the file's work-items section,
   never under the line. Run `tools/work share oq<n>`, which commits the
   file and links the line on `main` to it from the first commit.
4. `tools/work finish oq<n> -m "<where it stands now>"` commits the file as
   it stands and writes the line in its linked form.
5. Opening at birth: a design question that is left for later, or that is
   referenced from more than one doc, gets its tag the moment it surfaces,
   wherever it surfaced (a wiki pass, a stress pass, a build). A question
   that Dave and a session settle in the same chat needs no tag.

## 3. Investigating

The investigation lives in the OQ file's first sections, "What runs today"
and the cases, and nowhere else. No separate investigation file. The OQ
file is written in the main checkout (§1, "Who writes what"), and
`tools/work share oq<n>` commits it and links the OQ's line to it. An
investigation that only reads the code, the wiki, and the examples needs no
worktree. The survey files and probe tests below are written in the OQ's
worktree: run `tools/work worktree oq<n>` before writing the first one. It
makes the branch and the worktree and prints the directory.

- **Check against HEAD, not memory.** State what the compiler does today by
  compiling a spec that shows it. Rebuild `compiler/build/libs/compiler.jar`
  from committed source first; a jar built from uncommitted edits made
  `working-docs/examples/survey/check.sh` contradict the OQ (2026-11-10).
- **One survey file per spelling.** Each case is a `.velle` file under
  `working-docs/examples/survey/`, named
  `<nn>-<topic>-<accepted|refused|workaround>.velle`, with a line in that
  folder's README saying what it produces. `tools/work survey "<topic>-<accepted|refused|workaround>"
  "<what it spells> | <what the compiler says> | OQ<n>"` takes the next
  number, writes the README line on `main`, and prints the file to write on
  the branch; `--number <nn>` puts a second file of the same topic under
  the first one's number. The README is never edited by hand. `accepted` means it validates
  although the Reference does not admit it; `refused` means the compiler
  refuses it; `workaround` is what an author writes today instead.
- **A probe that needs the runtime is a test**, such as
  `compiler/src/test/kotlin/velle/runtime/LookupProbeTest.kt` for OQ74. The OQ cites
  the test by file and name. A claim with no checked-in artifact behind it
  is not a finding.
- **State the premise before any example.** Dave on OQ74 (2026-11-08): a
  previous session "kept conflating multiple other problems" because the
  file used one example's vocabulary as the question's. The plain-terms
  paragraph states the problem; the examples come after.
- **Keep words apart that name different things.** OQ74 kept "store key",
  what the store assigns a row, apart from "identifying values", what a
  human supplies, and never used "id" alone.
- **What belongs to another OQ goes there** the moment it comes up, with a
  one-line pointer left behind, even mid-discussion.
- **Findings from a stress pass** are gaps in Velle, never softened because
  the domain could live with them (`examples/CLAUDE.md`).

## 4. Asking Dave for a decision

Every decision Dave must make is written into the OQ file as its own
`### D<n>.` section **before** it is mentioned in chat (Dave, 2026-10-27:
"always make decisions in OQ files sections so I can answer them inline and
provide room for context"). The chat message points at the file and section.
It does not carry the decision list itself. When Dave answers, record the
answer in that section's `**Decided:**` paragraph and add `· Decided <date>`
to its header (shape in §1).

A session that stops to wait for Dave's answer runs
`tools/work waiting oq<n> "<the decision, by its label and a few words>"`,
so that `tools/work status` lists the OQ under what waits on him and the
file with the decision is committed on `main`, linked from the OQ's line. The same
command opens the file in the Velle project's window of IntelliJ IDEA when
IDEA is running, and never starts IDEA (Dave, 2026-11-28). Then run
`tools/work waiting oq<n> --answered` once he has answered (Dave,
2026-11-28).

To point Dave at an OQ's file at any other time, run
`tools/work view oq<n> [D<k>]`. It opens the file in IDEA, at the named
decision or at the first one not decided, and prints the path and line,
which go in the chat message.

Each decision section:

- Opens with the decision as one plain sentence Dave would say, yes-or-no
  where possible. The pros and cons come after, as short lists (Dave, 2026-10-12,
  on OQ49 S7: "worded in such a complicated way, it could have simply
  asked...").
- Asks Dave a question, explicitly and in so many words, with a question
  mark: "Does the compiler refuse a comparison between a text and a number?"
  A section that only describes a situation, a finding, or a recommendation
  is not a decision, because there is nothing for Dave to answer. Describing
  is not asking (Dave, 2026-11-11).
- Carries a recommendation. When the decision is whether the validator
  should reject a spec that Dave and the session wrote to test the
  validator, and the spec is questionable, the recommendation is to reject
  (Dave, 2026-12-07; root `CLAUDE.md`, "Judging a spec that tests the
  validator"). A recommendation to accept states the valid reading of the
  spec in a sentence a hypothetical author would say, and shows the spec in
  full context. Before recommending that the validator accept more, read
  the settled table of `QUESTIONS.md` and `checks.md` for an earlier
  decision that the new one would contradict, and name that decision in the
  section. This is a rule for how the session judges, and does not change
  what Velle answers with an error and what with an advisory.
- Weighs both sides, as pros and cons, not costs alone: what Velle gains
  and loses by doing the thing, and what it gains and loses by not doing it.
  Not doing it is an option with its own costs, such as a gap that stays
  open, a check that stays a runtime check, or a spelling a product owner
  keeps having to work around; name them (Dave, 2026-11-26: "I want to
  capture the costs of doing one thing vs not doing that thing"). When a
  decision has more than two options, each option gets its pros and cons.
  A section with this shape:

  ```
  **If we do it**
  - Pro: <what Velle gains>
  - Con: <what Velle loses or must start checking>

  **If we don't**
  - Pro: <what Velle keeps>
  - Con: <what stays missing or stays checked>
  ```

- Lists the pros and cons as consequences for Velle, not only as implementation
  work: what the compiler can no longer prove or must start checking (a
  design in which a wrong state cannot be represented beats one in which it
  is checked), what a product owner can no longer say or must now say, and
  which design principle in the root `CLAUDE.md` the change leans on or
  against, named. A motivation that Velle cannot read, such as the order of
  a list on the wire, is not a cost or a benefit; say so and drop it (Dave,
  2026-11-16, OQ137: "costs in terms of what velle can prove, describe, or
  other things that might go against the philosophy of velle that I might
  miss while I'm making these decisions").
- When a decision requires something of every statement of a kind, as "every
  query names its order" does, names the cases that have nothing to meet the
  requirement with, and says what can no longer be done for them. Find them
  in `examples/` before proposing, and pin one with a test. Requiring an
  order left a shape whose members are all references unreadable as a
  collection over REST, GraphQL, and the read API, and no decision listed
  that; it surfaced as OQ151 when Dave opened such a shape in the console
  (Dave, 2026-11-19: "this was the true cost of requiring ordering and
  should have been caught as a cost").
- Shows full-context Velle: the `shape` and `act` declarations with their
  field types in view, the `uses` lines, a comment per line saying what the
  compiler does with it, and the alternative spelled against the same spec.
  Bare fragments like `balance < 0` drew "it's not clear what the examples
  are in the text" (Dave, 2026-10-24, OQ65 D2).
- Names the source file of every example it mentions,
  `examples/<dir>/<name>.velle` or `working-docs/examples/survey/<name>.velle`.

Build questions that surface while a design is being settled get the same
treatment: a numbered place in the file, never only prose (Dave asked
"where are those questions" twice on 2026-11-09). When a question is answered
by a rule stated somewhere in the file, say in the same chat message exactly
where it went, by section.

### Removals apart from additions

An OQ that makes the compiler stop accepting something says so up front, as
its own half with its own decisions, apart from what is added in its place.
Each removal names what runs today and is lost: nothing, when the spelling
already fails at runtime; a working spelling, when it does not. A draft that
opens with "add these functions" and buries "the validator refuses X" inside
a recommendation hides a removal (Dave, 2026-11-10, OQ75: "this OQ is in an
inconsistent state").

### Dave's directions apart from my proposals

When recording where an OQ stands, keep what Dave said apart from what I
sketched ahead of his answer. A proposal is not settled because it is in the
file. OQ73 §8 and §9 are sketches; D1 to D19 await him. Do not present a
sketch as decided in a status line, a memory, or a chat summary.

## 5. Labels and rosters

A file that uses labeled items (D3, probe J, finding C1, S7) contains the
complete roster that resolves every label it uses. Add the label to the
roster in the same edit that first uses it (Dave, 2026-08-20: "you just
referenced 'probe J' but it's not in the list of probes").

## 6. The plan, then the build

When every decision carries `· Decided`, the file's last section, "The
build", is the implementation plan. It gathers each decision's "Proposed
changes" list in build order: code, regenerated output, wiki pages,
examples, tests, the settled row. It is mirrored by `- [ ]` items in the
file's own work-items section, never in `QUESTIONS.md`. Show Dave the
section before building. Then load the `implement` skill. The build begins
with `tools/work start oq<n> "<which session this is>"`, which turns the
design conversation's hold into the build's and makes the worktree when the
conversation made none.

### How long the file lives

Settled means Dave has answered every decision. Built means the result is
in the code and the wiki. The file lives until the build is merged.

**Do not delete the file when the last decision is answered.** It is deleted
in the commit that settles the build, and never while it is still being
revised. On 2026-11-11 I deleted OQ75 as soon as D3 was answered; Dave
reversed D3 an hour later and asked "where did OQ75 go?" and "how do you know
what to build?", and the file was rebuilt from the conversation. Precedent:
OQ74 stayed from its 2026-11-08 settlement until the 2026-11-09 build
commit.

**Do delete the file in the build commit.** Never keep a built OQ for its
reasoning or its deltas (Dave, 2026-10-24, after I kept OQ65). Reasoning is
git history. "If I want history, I'll use git." The settling commit's steps
are in the `implement` skill §4.

## 7. Reference direction

Working docs point at finalized docs. Finalized docs never point into
`working-docs/`, with one exception: `QUESTIONS.md` by name. In a wiki page
cite a bare tag, `OQ53`, with no path. In a working doc cite the tag and
`working-docs/QUESTIONS.md`, which is stable, not the file, which is deleted
at settling. Cite Reference pages as `Reference §N`, finalized docs by bare
name (`checks.md` V23).

## 8. Before reporting done

- Does the line of every OQ opened in this session say whether it needs a
  decision from Dave, and does the report to Dave name each one that does?

- Was every change to `QUESTIONS.md` and to the survey README made through
  `tools/work`, and every change to an OQ's file made in the main checkout
  by the session that holds the OQ, and committed with `tools/work share`?
  Does `git status` in the main checkout show no change to the file of an
  OQ this session holds?
- Is there any `- [ ]` line in `QUESTIONS.md`? There must be none; every
  work item is in an OQ file.
- Does every linked OQ line in `QUESTIONS.md` point at a file that exists,
  and does every file have a linked line, on `main`, including the file of
  an OQ this session still holds? (`ls working-docs/questions` against a
  grep.) An unlinked line has no file by design.
- Does any wiki page point into `working-docs/questions/`? It must not.
- Does the chat message point at the file and section for each decision,
  rather than restating the decisions?
- Does every open decision section put an explicit question to Dave, not
  only a description?
- Is every settled-but-unbuilt OQ still on disk?
- Read each paragraph written in this session once more as Dave would. Is
  every sentence complete, with its articles and verbs? Does any phrase
  stack nouns where a plain verb would say what the thing does? Does any
  sentence say "it" where the sentence could name the thing?
