# Velle

Velle is a language that captures the discussion between a product 
owner and an engineer. It documents a system's business rules in
an intuitive, expressive syntax, and provides the ability to 
validate them with proofs. It intentionally avoids traditional code
structures and syntax. Traditional code requires the engineer to 
translate business domain problems into the domain of running on a
digital computer with functions, variables, stack frames and memory.

The 
repo holds the compiler and runtime
(`compiler/`), stores (`stores/`), the API layer (`apis/`), the console
(`console/`), extension
libraries (`extensions/`), the skill an AI assistant loads to run a design
session (`skills/`), the example systems (`examples/`), the
documentation (`wiki/`), the working documents (`working-docs/`), and
the script that lets several sessions work at once (`tools/work`).

Each of `compiler/`, `wiki/`, `examples/`, and `apis/` has its own
`CLAUDE.md` with the rules for files under it. Two skills hold the
procedures: `oq` for opening, investigating, and deciding an open question,
and `implement` for implementing a decided one through to the commit that
settles it.

## Several sessions at once

Dave runs several sessions on this repository at the same time. The script
`tools/work` keeps them apart; `tools/work help` lists its commands.

- No session edits a file in the main checkout, `/Users/daveclay/code/velle`
  on the branch `main`, except the file of an OQ the session holds.
- Work on an OQ begins as a design conversation, on `main`, with no
  worktree (Dave, 2026-12-06: "the OQ file is first created on `main`,
  committed, then when any code needs to be modified, start the worktree").
  `tools/work start oq<n> --discuss "<which session this is>"` gives the OQ
  to this session alone and makes no branch. The session writes the OQ's
  file in the main checkout and talks the OQ through with Dave there.
- A worktree (a second checkout of the repository in another directory,
  under `.claude/worktrees/`, on a branch `oq<n>`) is made only when a file
  other than the OQ's file is to change. `tools/work start oq<n> "<which
  session this is>"` makes the worktree for a build, once Dave has decided
  and said to build, and takes over the design conversation's hold.
  `tools/work worktree oq<n>` makes the worktree for a design conversation
  whose investigation needs a survey file or a probe test. Every edit and
  every commit of those files happens in the worktree.
  `tools/work finish oq<n>` merges the branch, or only gives the OQ back
  when the OQ has no branch.
- An OQ's file is the one file a session writes in the main checkout (Dave,
  2026-12-04: "I need the OQ files in my current branch, not on the separate
  worktrees. Otherwise I can't find them"). The session that holds the OQ
  writes `working-docs/questions/OQ<n>-<slug>.md` under
  `/Users/daveclay/code/velle`, never the copy in its worktree, and runs
  `tools/work share oq<n>` after each edit Dave is to read. That command
  commits the file on `main` and links the OQ's line in `QUESTIONS.md` to
  it, one session at a time.
- A question that comes up during a build comes back to the main checkout,
  where Dave reads in IDEA (Dave, 2026-12-06). The build writes the question
  as a decision in the file of its OQ there, or opens a new OQ and writes
  that OQ's file there, and runs `tools/work waiting oq<n>`, which commits
  the file and opens it in IDEA. Nothing Dave is asked to read is left in a
  worktree.
- The session Dave is talking to works a design conversation itself, one
  conversation at a time, and never gives one to a worker (Dave,
  2026-12-06). When Dave leaves one OQ to talk about another, the first
  stays held with its file committed on `main`.
- Only builds go to workers. A session that is building an OQ and is given
  another OQ, to build or to talk about, gives each build to a worker of its
  own, started in the background in that OQ's worktree, and stays free to
  talk to Dave (the `implement` skill, "Managing sessions"). A worktree
  keeps the files of two OQs apart. It does not get them worked at the same
  time.
- `working-docs/QUESTIONS.md` and `working-docs/examples/survey/README.md`
  are written only by `tools/work`, on `main`. A branch that changes either
  is refused by `finish`. Read both from the main checkout, never from a
  branch's copy, which is out of date.
- Every newly opened OQ says at the front of its line whether it needs a
  decision from Dave. An OQ that a build opens and that needs no decision is
  built next without asking; one that needs his decision is reported to him
  (the `oq` skill §2, the `implement` skill §6, "The OQs a build opens").
- An OQ's line in `QUESTIONS.md` on `main` links to the OQ's file whenever
  it has one. `tools/work share oq<n>` writes the link while the OQ stays
  held.
- `tools/work view oq<n> [D<k>]` opens an OQ's file in IDEA, at the named
  decision or the first one not decided. A session points Dave at an OQ's
  file with it.
- `tools/work status` says which OQs are held and by whom, which wait on
  Dave, whether the slow example tests are running, and the last commit of
  `main` that passed them, which the branch `verified` points at.

## Working documents

`working-docs/` holds exactly `QUESTIONS.md`, `questions/` (one file per
open question, `OQ<n>-<slug>.md`), and `examples/` (survey specs that probe
a gap). Nothing else: no TODO file, no investigation or audit files.
`QUESTIONS.md` is a directory, one line per open question, and a question
whose context fits in its line has no file. Every work item has an OQ tag:
it is a `- [ ]` line in its OQ's file, or a tagged line of its own in
`QUESTIONS.md`, never a `- [ ]` there. See the `oq` skill before touching
any of it.

References run one way: working documents may cite the wiki and the code;
the wiki and the code never cite `working-docs/`, except `QUESTIONS.md` by
name and a bare OQ tag. Reasoning that settled a question is not kept
anywhere; history is git.

## Writing for Dave

These rules apply to every OQ file, every working document, every commit
message, and every chat message.

- Lead with the decision or the answer in one plain sentence Dave would
  say, yes-or-no where possible. Costs and tradeoffs come after, as a short
  list.
- No shorthand, and never a term of your own invention. A term is a Velle
  keyword, an everyday word, or a term shared among professionals that is in
  `wiki/Normative/GLOSSARY.md` and glossed at first use. A document-local term is
  defined in a sentence the first time it appears.
- Write in complete, grammatical sentences (Dave, 2026-12-06). Never drop
  an article (a, an, the) or a linking verb (is, are, was) to save space.
- Use plain, everyday verbs. When a technical term is required, say what
  the thing does in concrete terms instead of stacking nouns together. Write
  "the service that checks user permissions", never "the authz validation
  layer".
- Vary the rhythm. Mix short sentences with medium ones, so that a
  paragraph does not read like a list of bullet points with the bullets
  removed.
- Avoid the pronoun "it" (Dave, 2026-12-06). Name the thing that the
  pronoun would stand for, so the reader never has to work out what is
  meant. Write "the compiler rejects the file", never "it rejects it".
- Write in two passes. Working out a complicated topic and writing the
  prose at the same time produces dense shorthand. First collect the facts,
  the edge cases, and the technical terms in rough form, which Dave never
  sees. Then rewrite them as an explanation for a smart colleague who has
  not looked at this code. Only the second version is shown.
- An example of the difference. Bad: "Init process handles config hydration
  and validates schema parity pre-boot. Failure triggers fallback state."
  Good: "When the app starts up, the app loads your configuration settings
  and checks that the settings match the expected format. If any setting is
  missing or invalid, the app falls back to safe defaults."
- Slang is acceptable in a chat message and nowhere else (Dave, 2026-11-28).
  An OQ file, a line of `QUESTIONS.md`, every other working document, the
  wiki, a skill, code, a tool's commands and messages, a commit message, and
  anything a member of the public reads use the plain word: "merge" or
  "finish", never "land".
- Every mention of example code names its file,
  `examples/<system>/<system>.velle` or
  `working-docs/examples/survey/<name>.velle`, and the rule or shape by name.
- Velle code shown to Dave is full-context: the `shape` and `act`
  declarations with field types in view, the `uses` lines, and a comment per
  line saying what the compiler does with it. Never a bare fragment.
- Every evidence claim points at a checked-in artifact: a test, a file, a
  source line. Session output is not evidence. If the artifact does not
  exist, create it.
- A document that uses labels (D3, probe J, finding C1) holds the complete
  roster resolving every label it uses, updated in the same edit.
- Say "query" for one read request. "Question" is reserved for the
  questions for Dave.
- No em-dashes. Start a new sentence instead. Dates are absolute.
- Every decision for Dave is written into the OQ file as its own section
  before it is mentioned in chat; the chat message points at the file and
  section. When Dave says "let's talk about this", stop editing and reason
  in chat; the document is written once, afterwards.
- When Dave calls a construct awkward while saying the use case is
  legitimate, step back to whether the construct should exist at all before
  fixing its form.

## Kotlin code

Dave's rules for every Kotlin file in the repo, hand-written or emitted by
the compiler. For emitted code the rule binds the generator that writes it.

- A variable is named for what it contains. The name says what the value
  is, not what it is used for or where it came from.
- Never a single-character variable name, including loop and lambda
  parameters. Write `it` out as a named parameter when the body is more than
  one expression.
- Prefer human readability over short code. A longer spelling that reads at
  a glance beats a shorter one that has to be worked out.
- Keep indentation to a minimum. A nested loop or block is refactored into
  its own named function rather than indented further.

## Judging a spec that tests the validator

This rule is about how Dave and a session work on Velle (Dave, 2026-12-07).
The rule says nothing about how Velle validates, or about whether a spec
draws an error or an advisory. Those are in "Design principles" below.

- Dave and a session write specs to test the validator, and then judge
  whether the validator should reject each one. When a spec is
  questionable, the judgment is to reject.
- The test is whether the spec has a sensible reading. The validator is
  refined to accept a rejected spec only when the spec has a valid reading
  by a hypothetical author. A session does not argue for leniency toward a
  spec whose author is not clear or explicit.
- The judgment is subjective. The rule exists to stop the back and forth of
  the week before 2026-12-07, in which a narrow decision to accept
  contradicted an earlier decision without Dave noticing.
- The goal is a validator the public can use: expressive of whatever their
  business needs, flexible in what the validator can do, and still vigilant
  where the author is not clear.

## Design principles

Dave's, stated while deciding questions. They decide new questions by
default and are not applied back over existing choices without his say.

- A system's state changes only when something external happens to it: a
  tick of a scheduler or an incoming act. An incoming act is an input to the
  state, not a member of it; what lasts is what the rules record.
- A design in which a wrong state cannot be represented beats one in which
  it is checked.
- The compiler errors when a statement's meaning is undefined. It advises
  when the meaning is defined but the author may not have intended it, and
  the advisory is silenced by an explicit spelling.
- Rejections are as much the system's information as committed state. For
  each `never` the author chooses whether a violation is refused at the door
  or recorded as a finding; the language never decides that. A rejection,
  from an act or from a tick, must reach a human with what was rejected and
  why.
- A `never` declares a prohibition: a refusal (binds the caller, over a
  transient act), a constraint (binds the books, over a persistent shape),
  or a guarantee (binds the spec's own rules, proven). Use those words.
- A text is read as another type only by a function with an absent result,
  `number(value)`, never by a comparison that reads it silently.
- An extension type is one value and its mapping; a value with parts is a
  shape. A type says nothing about storage; storage is a binding per type
  and store. Custom functions outrank custom types.
- Velle codes to its own extension interfaces (`compiler/CLAUDE.md`).
- A binding is a library. The owner of the spec chooses which bindings
  their system runs with by what they put on the classpath, and replaces one
  with a bug as they would any library. Velle never overrides that choice.
- The store API is agnostic to how and where records are stored
  (`compiler/CLAUDE.md`).
- Velle captures the product-owner and engineer conversation as a pure
  business layer. Arbitrary input from a form or a sync is not part of
  Velle; it is pushed to the APIs.
- Velle UI, a separate sub-project (OQ73), separates the UX description,
  the UI component mapping, and styling into three languages, as Velle
  separates its domains. Nothing in a UX declaration names a widget, a
  position, a colour, or a size.
- The closure tree rule in Reference §6 is a limitation, not a principle.
  Do not defend it.
- Do not extend one stated goal into a principle that decides other
  questions.
