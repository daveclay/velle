#!/usr/bin/env bash
# Tests tools/work against a throwaway repository with an origin of its own.
# Run: tools/work-test.sh. It prints one line per check and exits non-zero
# when any check fails. Nothing in the real repository is touched.

set -uo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/work"
SANDBOX=$(mktemp -d)
trap 'rm -rf "$SANDBOX"' EXIT
REPOSITORY=""
FAILED_CHECKS=0
OUTPUT=""

work() {
  (cd "${CALLED_FROM:-$REPOSITORY}" && WORK_IDEA="$SANDBOX/idea" WORK_IDEA_RUNNING="${IDEA_RUNNING:-false}" WORK_NO_REEXEC=1 WORK_TODAY=2026-11-28 WORK_START_TEST="${START_TEST:-0}" WORK_LOCK_WAIT=5 \
    WORK_FAST_TESTS="${FAST_TESTS:-true}" WORK_EXAMPLE_COMPILE="${EXAMPLE_COMPILE:-true}" WORK_SLOW_TESTS="${SLOW_TESTS:-true}" "$SCRIPT" "$@" 2>&1)
}

in_repository() {
  git -C "$REPOSITORY" "$@"
}

worktree_of() {
  echo "$REPOSITORY/.claude/worktrees/$1"
}

questions() {
  cat "$REPOSITORY/working-docs/QUESTIONS.md"
}

check() {
  local description=$1
  shift
  if "$@" >/dev/null 2>&1; then
    echo "ok      $description"
  else
    echo "FAILED  $description"
    FAILED_CHECKS=$((FAILED_CHECKS + 1))
  fi
}

# Runs a work command that must succeed, keeping what it printed in OUTPUT.
succeeds() {
  local description=$1
  shift
  if OUTPUT=$(work "$@"); then
    echo "ok      $description"
  else
    echo "FAILED  $description: $OUTPUT"
    FAILED_CHECKS=$((FAILED_CHECKS + 1))
  fi
}

# Runs a work command that must be refused with the given words in its message.
refuses() {
  local description=$1 expected_words=$2
  shift 2
  if OUTPUT=$(work "$@"); then
    echo "FAILED  $description: it was not refused"
    FAILED_CHECKS=$((FAILED_CHECKS + 1))
  elif [[ "$OUTPUT" != *"$expected_words"* ]]; then
    echo "FAILED  $description: the message was: $OUTPUT"
    FAILED_CHECKS=$((FAILED_CHECKS + 1))
  else
    echo "ok      $description"
  fi
}

output_says() {
  [[ "$OUTPUT" == *"$1"* ]]
}

questions_say() {
  questions | grep -qF -- "$1"
}

questions_do_not_say() {
  ! questions | grep -qF -- "$1"
}

commit_in() {
  local directory=$1 message=$2
  git -C "$directory" add -A
  git -C "$directory" commit -q -m "$message"
}

# A repository with two open questions, one of them with a file and two work
# items, one settled row, and one survey file with its README row.
new_repository() {
  REPOSITORY="$SANDBOX/repository-$RANDOM$RANDOM"
  git init -q --bare "$REPOSITORY-origin"
  git init -q -b main "$REPOSITORY"
  REPOSITORY=$(cd "$REPOSITORY" && pwd -P)
  in_repository config user.email "test@example.invalid"
  in_repository config user.name "Work Test"
  in_repository remote add origin "$REPOSITORY-origin"
  echo ".claude/worktrees/" > "$REPOSITORY/.gitignore"
  mkdir -p "$REPOSITORY/working-docs/questions" "$REPOSITORY/working-docs/examples/survey" "$REPOSITORY/compiler"
  cat > "$REPOSITORY/working-docs/QUESTIONS.md" <<'QUESTIONS'
# Open questions

One line per open question (next free: OQ5).

## Acts

- **OQ1** — Make an act say who asked · opened 2026-11-01
- **[OQ2](questions/OQ2-second.md)** — Decide what a read returns · opened 2026-11-02; 2 work items

## Reads

## Settled

| tag | retired to |
|---|---|
| OQ0 — the first question | Reference §1 |
QUESTIONS
  cat > "$REPOSITORY/working-docs/questions/OQ2-second.md" <<'OQ_FILE'
# OQ2 — Decide what a read returns

## 4. Work items

- [ ] Write the first thing
- [ ] Write the second thing
OQ_FILE
  cat > "$REPOSITORY/working-docs/examples/survey/README.md" <<'README'
# The survey examples

| file | spells | says | OQ |
|---|---|---|---|
| `01-old-refused` | an old spelling | refused | OQ2 |
README
  echo "-- an old spelling" > "$REPOSITORY/working-docs/examples/survey/01-old-refused.velle"
  echo "compiler" > "$REPOSITORY/compiler/Compiler.kt"
  commit_in "$REPOSITORY" "A repository to test tools/work in"
  in_repository push -q origin main
}

echo "start"
new_repository
succeeds "start takes the OQ" start oq1 "first session"
check "start prints the worktree" output_says "$(worktree_of oq1)"
check "start says where the OQ's file is written, in the main checkout" output_says "$REPOSITORY/working-docs/questions/OQ1-<slug>.md"
check "start creates the branch" in_repository show-ref --verify -q refs/heads/oq1
check "start creates the worktree" test -d "$(worktree_of oq1)"
check "start writes the flag at the front of the line" questions_say "- **OQ1** — (being built since 2026-11-28) Make an act say who asked"
check "start commits the flag alone" test "$(in_repository log -1 --format=%s)" = "OQ1: build started"
check "start pushes the flag" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
refuses "a second start of a held OQ is refused" "OQ1 is held" start oq1 "second session"
check "the refusal names the holder" output_says "first session"
refuses "start of an OQ with no open line is refused" "no open line" start oq9 "first session"
refuses "start of a settled OQ is refused" "no open line" start oq0 "first session"
refuses "start with no label is refused" "needs a label" start oq2
succeeds "start --discuss takes the OQ for a design conversation" start oq2 --discuss "design talk"
check "the flag says being discussed" questions_say "(being discussed since 2026-11-28) Decide what a read returns"
check "start --discuss commits the flag alone" test "$(in_repository log -1 --format=%s)" = "OQ2: discussion started"
check "start --discuss makes no branch" test -z "$(in_repository branch --list oq2)"
check "start --discuss makes no worktree" test ! -d "$(worktree_of oq2)"
check "start --discuss says where the OQ's file is, in the main checkout" output_says "$REPOSITORY/working-docs/questions/OQ2-second.md"
check "start --discuss names the command that makes the worktree" output_says "work worktree oq2"
refuses "a second design conversation of a held OQ is refused" "OQ2 is held" start oq2 --discuss "another talk"

echo "a design conversation, then its worktree, then its build"
new_repository
refuses "worktree of an OQ nobody holds is refused" "is not held" worktree oq2
succeeds "start --discuss" start oq2 --discuss "design talk"
succeeds "resume of a design conversation with no branch" resume oq2 --discuss
check "resume makes no worktree for it" test ! -d "$(worktree_of oq2)"
check "resume says where the OQ's file is" output_says "$REPOSITORY/working-docs/questions/OQ2-second.md"
check "resume names the next item" output_says "- [ ] Write the first thing"
succeeds "status of a design conversation with no branch" status
check "status says the OQ has no worktree" output_says "no branch and no worktree"
succeeds "worktree makes the branch and the worktree of a held OQ" worktree oq2
check "worktree prints the directory" output_says "$(worktree_of oq2)"
check "the branch exists" in_repository show-ref --verify -q refs/heads/oq2
check "the worktree exists" test -d "$(worktree_of oq2)"
check "the OQ is still being discussed" questions_say "(being discussed since 2026-11-28) Decide what a read returns"
succeeds "worktree a second time changes nothing" worktree oq2
check "the second call prints the same directory" output_says "$(worktree_of oq2)"
succeeds "start of the build takes over the design conversation" start oq2 "builder"
check "start says whose conversation is over" output_says "design talk"
check "start prints the worktree the conversation made" output_says "$(worktree_of oq2)"
check "the flag says being built" questions_say "(being built since 2026-11-28) Decide what a read returns"
check "the flag is written once" test "$(questions | grep -c 'being ')" = "1"
refuses "a second build of a held OQ is refused" "OQ2 is held" start oq2 "second builder"
refuses "a design conversation of an OQ being built is refused" "OQ2 is held" start oq2 --discuss "late talk"
succeeds "start --discuss of another OQ" start oq1 --discuss "design talk"
succeeds "start of a build whose conversation made no worktree" start oq1 "builder"
check "start makes the branch" in_repository show-ref --verify -q refs/heads/oq1
check "start makes the worktree" test -d "$(worktree_of oq1)"

echo "two starts at the same moment"
new_repository
work start oq1 "session A" > "$SANDBOX/start-a" &
work start oq1 "session B" > "$SANDBOX/start-b" &
wait
check "exactly one of two starts at once takes the OQ" test "$(cat "$SANDBOX/start-a" "$SANDBOX/start-b" | grep -c 'is yours')" = "1"
check "the flag is written once" test "$(questions | grep -c 'being built since')" = "1"

echo "open and reword"
new_repository
succeeds "open adds a line" open --no-decision "acts" "Make an act refuse a late request"
check "open prints the tag" output_says "OQ5"
check "open raises next free" questions_say "next free: OQ6"
check "open puts the line at the end of its section" test "$(questions | grep -n 'OQ5' | cut -d: -f1)" = "$(( $(questions | grep -n 'OQ2' | cut -d: -f1) + 1 ))"
succeeds "open adds a line to a section that has none" open --decision "reads" "Decide whether a read says its order"
check "the second open takes the next tag" questions_say "- **OQ6** — Needs Dave's decision. Decide whether a read says its order"
check "the line stands under its heading" test "$(questions | grep -n 'OQ6' | cut -d: -f1)" -gt "$(questions | grep -n '^## Reads' | cut -d: -f1)"
check "the line stands above the settled table" test "$(questions | grep -n 'OQ6' | cut -d: -f1)" -lt "$(questions | grep -n '^## Settled' | cut -d: -f1)"
check "open says the OQ needs no decision" questions_say "- **OQ5** — Needs no decision. Make an act refuse a late request"
refuses "open that does not say whether Dave decides is refused" "needs a decision from Dave" open "acts" "A line"
refuses "open whose line carries the sentence itself is refused" "out of the line" open --decision "acts" "Needs no decision. A line"
refuses "reword that drops the opening sentence is refused" "begins with" reword oq5 "Make an act refuse a late request"
succeeds "reword may change the opening sentence" reword oq5 "Needs Dave's decision. Decide whether an act refuses a late request"
refuses "open under a section that does not exist is refused" "no section" open --no-decision "nonsense" "A line"
succeeds "start before reword" start oq2 "worker"
succeeds "reword replaces the text" reword oq2 "Decide what a read returns · D1 awaits Dave"
check "reword keeps the link and the flag" questions_say "- **[OQ2](questions/OQ2-second.md)** — (being built since 2026-11-28) Decide what a read returns · D1 awaits Dave"

echo "finish"
new_repository
succeeds "start for the build" start oq2 "worker"
echo "changed" > "$(worktree_of oq2)/working-docs/QUESTIONS.md"
commit_in "$(worktree_of oq2)" "A change to QUESTIONS.md on the branch"
refuses "finish refuses a branch that changes QUESTIONS.md" "Only this script writes that file" finish oq2 -m "a read returns its records"
git -C "$(worktree_of oq2)" reset -q --hard HEAD~1
echo "changed" >> "$(worktree_of oq2)/working-docs/examples/survey/README.md"
commit_in "$(worktree_of oq2)" "A change to the survey README on the branch"
refuses "finish refuses a branch that changes the survey README" "work survey" finish oq2 -m "a read returns its records"
git -C "$(worktree_of oq2)" reset -q --hard HEAD~1

echo "built" > "$(worktree_of oq2)/compiler/Reads.kt"
commit_in "$(worktree_of oq2)" "Reads return their records"
git -C "$(worktree_of oq2)" rm -q working-docs/examples/survey/01-old-refused.velle
commit_in "$(worktree_of oq2)" "OQ2 settled"
echo "untracked" > "$(worktree_of oq2)/compiler/Unfinished.kt"
refuses "finish refuses a worktree with uncommitted changes" "uncommitted changes" finish oq2 -m "a read returns its records"
rm "$(worktree_of oq2)/compiler/Unfinished.kt"
FAST_TESTS=false refuses "finish refuses a branch whose tests fail" "its tests fail" finish oq2 -m "a read returns its records"
check "a refused branch is still there" in_repository show-ref --verify -q refs/heads/oq2
EXAMPLE_COMPILE="echo 'e: file://$(worktree_of oq2)/examples/shop/output/Givens.kt:12:1 does not implement somePrescription' && echo generated > examples-generated.txt && false" \
  refuses "finish refuses a branch the examples do not compile with" "examples do not compile with it" finish oq2 -m "a read returns its records"
check "the refusal names the file and line" output_says "examples/shop/output/Givens.kt:12:1 does not implement somePrescription"
check "the files the compile generated are discarded" test ! -e "$(worktree_of oq2)/examples-generated.txt"
check "a branch refused for its examples is still there" in_repository show-ref --verify -q refs/heads/oq2
refuses "finish refuses a settled row for another OQ" "settled row must read" finish oq2 -m "a read returns its records" --settled "| OQ7 — another | Reference §1 |"

echo "more code" > "$REPOSITORY/compiler/Other.kt"
commit_in "$REPOSITORY" "Code finishes on main from elsewhere"
refuses "finish refuses a branch that is not rebased on main" "not rebased on main" finish oq2 -m "a read returns its records"
git -C "$(worktree_of oq2)" rebase -q main
succeeds "an open on main does not make a rebased branch stale" open --no-decision "acts" "A line opened while the branch waits"
sed -i.bak 's/- \[ \] Write the first thing/- [x] Write the first thing/' "$REPOSITORY/working-docs/questions/OQ2-second.md"
rm "$REPOSITORY/working-docs/questions/OQ2-second.md.bak"
echo "# OQ1 — Make an act say who asked" > "$REPOSITORY/working-docs/questions/OQ1-who-asked.md"
succeeds "finish merges a rebased, passing branch" finish oq2 -m "a read returns its records" --settled "| OQ2 — what a read returns | Reference §22 |"
check "the merge commit names the OQ" test "$(in_repository log -1 --format=%s)" = "Merge OQ2: a read returns its records"
check "the merge is one merge commit" test "$(in_repository rev-list --parents -1 HEAD | wc -w | tr -d ' ')" = "3"
check "the branch's code is on main" test -f "$REPOSITORY/compiler/Reads.kt"
check "the OQ's line is gone" questions_do_not_say "**[OQ2]"
check "finish deletes the settled OQ's file from the main checkout, uncommitted marks and all" test ! -e "$REPOSITORY/working-docs/questions/OQ2-second.md"
check "the deletion is committed" test -z "$(in_repository ls-files working-docs/questions/OQ2-second.md)"
check "the file another session is writing in the main checkout is left alone" test "$(in_repository status --porcelain --untracked-files=all)" = "?? working-docs/questions/OQ1-who-asked.md"
check "the flag is gone" questions_do_not_say "being built"
check "the settled row is at the top of the table" test "$(questions | grep -n '^| OQ2' | cut -d: -f1)" = "$(( $(questions | grep -n '^|---' | cut -d: -f1) + 1 ))"
check "the row of the deleted survey file is gone" test "$(grep -c '01-old-refused' "$REPOSITORY/working-docs/examples/survey/README.md")" = "0"
check "the branch is deleted" test -z "$(in_repository branch --list oq2)"
check "the worktree is removed" test ! -d "$(worktree_of oq2)"
check "the merge is pushed" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
check "the slow tests are asked for" test -e "$REPOSITORY/.git/work/test-requested"
check "finish says the examples are not yet run" output_says "examples not yet run"

echo "finish called from inside the worktree it removes"
new_repository
succeeds "start" start oq1 "worker"
echo "built" > "$(worktree_of oq1)/compiler/Acts.kt"
commit_in "$(worktree_of oq1)" "Acts say who asked"
CALLED_FROM="$(worktree_of oq1)" START_TEST=1 succeeds "finish from inside the worktree" finish oq1 -m "an act says who asked"
check "the worktree is removed" test ! -d "$(worktree_of oq1)"
for second in 1 2 3 4 5 6 7 8 9 10; do
  [ "$(in_repository rev-parse -q --verify verified)" = "$(in_repository rev-parse main)" ] && break
  sleep 1
done
check "the slow run that finish started still ran, and passed" test "$(in_repository rev-parse -q --verify verified)" = "$(in_repository rev-parse main)"
check "the request is used up" test ! -e "$REPOSITORY/.git/work/test-requested"

echo "finish of a design conversation that wrote only the OQ's file"
new_repository
succeeds "start --discuss" start oq1 --discuss "design talk"
echo "# OQ1 — Make an act say who asked" > "$REPOSITORY/working-docs/questions/OQ1-who-asked.md"
FAST_TESTS=false succeeds "finish with no branch runs no tests and merges nothing" finish oq1 -m "its file is written"
check "finish says nothing was merged" output_says "nothing was merged"
check "the line stays, linked to its new file, with no flag" questions_say "- **[OQ1](questions/OQ1-who-asked.md)** — Make an act say who asked"
check "finish commits the file written in the main checkout" test "$(in_repository show HEAD:working-docs/questions/OQ1-who-asked.md)" = "# OQ1 — Make an act say who asked"
check "the commit is pushed" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
check "the main checkout is clean" test -z "$(in_repository status --porcelain)"
check "no slow run is asked for" test ! -e "$REPOSITORY/.git/work/test-requested"
succeeds "the OQ can be taken again" start oq1 --discuss "the talk goes on"
succeeds "release of a design conversation with no branch" release oq1
check "release removes the flag" questions_do_not_say "being discussed"
check "release says there was no branch" output_says "had no branch"
refuses "finish of an OQ with no branch that nobody holds is refused" "is not held" finish oq1 -m "nothing"

echo "finish of a design conversation with a survey file"
new_repository
succeeds "start --discuss" start oq1 --discuss "design talk"
succeeds "worktree for the survey file" worktree oq1
echo "# OQ1 — Make an act say who asked" > "$REPOSITORY/working-docs/questions/OQ1-who-asked.md"
echo "-- a new spelling" > "$(worktree_of oq1)/working-docs/examples/survey/02-new-refused.velle"
commit_in "$(worktree_of oq1)" "OQ1: a survey file"
FAST_TESTS=false succeeds "finish of working documents alone runs no tests" finish oq1 -m "its file is written"
check "the line stays, linked to its new file, with no flag" questions_say "- **[OQ1](questions/OQ1-who-asked.md)** — Make an act say who asked"
check "finish commits the file written in the main checkout" test "$(in_repository show HEAD:working-docs/questions/OQ1-who-asked.md)" = "# OQ1 — Make an act say who asked"
check "the branch's survey file is on main" test -f "$REPOSITORY/working-docs/examples/survey/02-new-refused.velle"
check "the main checkout is clean" test -z "$(in_repository status --porcelain)"
check "no slow run is asked for" test ! -e "$REPOSITORY/.git/work/test-requested"

echo "share"
new_repository
OQ1_FILE="$REPOSITORY/working-docs/questions/OQ1-who-asked.md"
oq1_file_on_main_says() {
  in_repository show HEAD:working-docs/questions/OQ1-who-asked.md | grep -qx -- "$1"
}
succeeds "start --discuss before share" start oq1 --discuss "design talk"
refuses "share of an OQ with no file is refused" "has no file" share oq1
echo "# OQ1 — Make an act say who asked" > "$OQ1_FILE"
echo "written by the session that holds OQ2" >> "$REPOSITORY/working-docs/questions/OQ2-second.md"
succeeds "share commits the file written in the main checkout" share oq1
check "the file is committed on main" oq1_file_on_main_says "# OQ1 — Make an act say who asked"
check "the commit is pushed" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
check "the line is linked and still flagged" questions_say "- **[OQ1](questions/OQ1-who-asked.md)** — (being discussed since 2026-11-28) Make an act say who asked"
check "share makes no worktree" test ! -d "$(worktree_of oq1)"
check "share leaves another OQ's file uncommitted" test "$(in_repository status --porcelain)" = " M working-docs/questions/OQ2-second.md"
in_repository checkout -q -- working-docs/questions/OQ2-second.md
HEAD_BEFORE_SHARE=$(in_repository rev-parse main)
succeeds "share with nothing new" share oq1
check "share with nothing new commits nothing" test "$(in_repository rev-parse main)" = "$HEAD_BEFORE_SHARE"
succeeds "worktree for the survey file" worktree oq1
echo "-- a new spelling" > "$(worktree_of oq1)/working-docs/examples/survey/02-new-refused.velle"
commit_in "$(worktree_of oq1)" "OQ1: a survey file"
echo "D1" >> "$OQ1_FILE"
printf '#!/bin/sh\necho "$*" >> "%s/opened-in-idea"\n' "$SANDBOX" > "$SANDBOX/idea"
chmod +x "$SANDBOX/idea"
IDEA_RUNNING=true succeeds "waiting shares what was written since" waiting oq1 "D1"
sleep 1
check "waiting opens the file on main in the project's IDEA window when IDEA is running" grep -qx "$REPOSITORY $OQ1_FILE" "$SANDBOX/opened-in-idea"
rm -f "$SANDBOX/opened-in-idea"
succeeds "waiting when IDEA is not running" waiting oq1 "D1"
sleep 1
check "waiting does not start IDEA" test ! -e "$SANDBOX/opened-in-idea"
check "main has the later text" oq1_file_on_main_says "D1"
check "the survey file written on the branch is on main" test -f "$REPOSITORY/working-docs/examples/survey/02-new-refused.velle"
echo "D2" >> "$OQ1_FILE"
succeeds "finish after a share" finish oq1 -m "D1 and D2 await Dave"
check "main has the last text" oq1_file_on_main_says "D2"
check "the line keeps its link and loses its flag" questions_say "- **[OQ1](questions/OQ1-who-asked.md)** — Make an act say who asked"
succeeds "start of a build before share" start oq2 "builder"
echo "code" > "$(worktree_of oq2)/code.txt"
commit_in "$(worktree_of oq2)" "OQ2: code"
sed -i.bak 's/- \[ \] Write the first thing/- [x] Write the first thing/' "$REPOSITORY/working-docs/questions/OQ2-second.md"
rm "$REPOSITORY/working-docs/questions/OQ2-second.md.bak"
succeeds "share of an OQ whose branch has code commits its file" share oq2
check "the mark is committed on main" test "$(in_repository show HEAD:working-docs/questions/OQ2-second.md | grep -c '^- \[x\]')" = "1"
check "the branch's code is not on main" test ! -e "$REPOSITORY/code.txt"
succeeds "waiting on a branch with code still marks it" waiting oq2 "D1"
succeeds "status after waiting" status
check "status lists it as waiting" output_says "OQ2  D1"

echo "finish of a branch that changes only CLAUDE.md files and skills"
new_repository
succeeds "start" start oq1 "worker"
mkdir -p "$(worktree_of oq1)/.claude/skills/implement"
echo "a rule" > "$(worktree_of oq1)/CLAUDE.md"
echo "a rule for the compiler" > "$(worktree_of oq1)/compiler/CLAUDE.md"
echo "a skill" > "$(worktree_of oq1)/.claude/skills/implement/SKILL.md"
commit_in "$(worktree_of oq1)" "Rules and a skill"
FAST_TESTS=false succeeds "finish of CLAUDE.md files and skills alone runs no tests" finish oq1 -m "the rules are written"
check "the rules are on main" test -f "$REPOSITORY/compiler/CLAUDE.md"
check "no slow run is asked for" test ! -e "$REPOSITORY/.git/work/test-requested"
succeeds "start again" start oq2 "worker"
echo "a rule" >> "$(worktree_of oq2)/CLAUDE.md"
echo "code" > "$(worktree_of oq2)/compiler/CLAUDE.md.kt"
commit_in "$(worktree_of oq2)" "A rule and some code"
FAST_TESTS=false refuses "a branch that also changes code still runs its tests" "its tests fail" finish oq2 -m "a rule and some code"

echo "resume, release, waiting, status"
new_repository
succeeds "start" start oq2 "worker under the reads round"
sed -i.bak 's/- \[ \] Write the first thing/- [x] Write the first thing/' "$REPOSITORY/working-docs/questions/OQ2-second.md"
rm "$REPOSITORY/working-docs/questions/OQ2-second.md.bak"
echo "first" > "$(worktree_of oq2)/compiler/First.kt"
commit_in "$(worktree_of oq2)" "OQ2: write the first thing"
succeeds "share commits the mark" share oq2
echo "half done" > "$(worktree_of oq2)/compiler/Second.kt"
succeeds "resume of a held OQ" resume oq2
check "resume prints the worktree" output_says "$(worktree_of oq2)"
check "resume says where the OQ's file is" output_says "$REPOSITORY/working-docs/questions/OQ2-second.md"
check "resume lists the item that is done" output_says "- [x] Write the first thing"
check "resume names the next item" output_says "- [ ] Write the second thing"
check "resume shows the uncommitted changes" output_says "compiler/Second.kt"
succeeds "waiting marks the OQ" waiting oq2 "D1, whether a read is ordered"
succeeds "status" status
check "status lists what waits on Dave first" test "$(echo "$OUTPUT" | head -2 | tr '\n' ' ')" = "Waiting on Dave   OQ2  D1, whether a read is ordered "
check "status names the session" output_says "worker under the reads round"
check "status counts the items" output_says "1 of 2 items done"
check "status says uncommitted changes" output_says "uncommitted changes"
check "status says no commit has passed" output_says "no commit of main has passed yet"
succeeds "waiting --answered clears the mark" waiting oq2 --answered
succeeds "status again" status
check "nothing waits on Dave" test "$(echo "$OUTPUT" | grep -c 'Waiting on Dave')" = "0"
succeeds "release gives the OQ back" release oq2
check "release removes the flag" questions_do_not_say "being built"
check "release keeps the branch" in_repository show-ref --verify -q refs/heads/oq2
refuses "start of a released OQ points at resume" "work resume oq2" start oq2 "another session"
succeeds "resume takes a released OQ again" resume oq2
check "resume writes the flag again" questions_say "(being built since 2026-11-28) Decide what a read returns"
refuses "resume of an OQ with no branch is refused" "no branch" resume oq1

echo "view"
new_repository
printf '#!/bin/sh\necho "$*" >> "%s/opened-in-idea"\n' "$SANDBOX" > "$SANDBOX/idea"
chmod +x "$SANDBOX/idea"
opened_in_idea() {
  sleep 1
  grep -qx -- "$1" "$SANDBOX/opened-in-idea"
}
cat > "$REPOSITORY/working-docs/questions/OQ2-second.md" <<'OQ_FILE'
# OQ2 — Decide what a read returns

### D1. A read returns its records · Decided 2026-11-20

### D2. A read says its order

### D3. A read says its count

## 4. Work items
OQ_FILE
commit_in "$REPOSITORY" "OQ2: its decisions"
OQ2_ON_MAIN="$REPOSITORY/working-docs/questions/OQ2-second.md"
IDEA_RUNNING=true succeeds "view of an OQ nobody holds" view oq2
check "view prints the copy on main" output_says "$OQ2_ON_MAIN"
check "view says it is in the main checkout" output_says "in the main checkout:"
check "view opens main's copy at the first decision not decided" opened_in_idea "$REPOSITORY --line 5 $OQ2_ON_MAIN"
rm -f "$SANDBOX/opened-in-idea"
IDEA_RUNNING=true succeeds "view of a named decision" view oq2 D3
check "view opens at the heading of the named decision" opened_in_idea "$REPOSITORY --line 7 $OQ2_ON_MAIN"
rm -f "$SANDBOX/opened-in-idea"
IDEA_RUNNING=true refuses "view of a decision the file does not have" "D1, D2, D3" view oq2 D9
check "the refusal names the missing decision" output_says "D9"
check "a refused view opens nothing" test ! -e "$SANDBOX/opened-in-idea"
succeeds "view when IDEA is not running" view oq2 D2
check "view says IDEA is not running" output_says "IDEA is not running"
check "view prints the line when IDEA is not running" output_says "line 5"
check "view does not start IDEA" test ! -e "$SANDBOX/opened-in-idea"
succeeds "start before a view of a held OQ" start oq2 "worker"
sed -i.bak 's/^### D2. A read says its order$/### D2. A read says its order · Decided 2026-11-29/' "$OQ2_ON_MAIN"
rm "$OQ2_ON_MAIN.bak"
echo "code" > "$(worktree_of oq2)/compiler/Reads.kt"
commit_in "$(worktree_of oq2)" "OQ2: code"
HEAD_BEFORE_VIEW=$(in_repository rev-parse main)
QUESTIONS_BEFORE_VIEW=$(questions)
CALLED_FROM="$(worktree_of oq2)" IDEA_RUNNING=true succeeds "view of a held OQ from inside its worktree" view OQ2
check "view prints the file in the main checkout, not the worktree's old copy" test "$(echo "$OUTPUT" | grep -c "^$OQ2_ON_MAIN$")" = "1"
check "view says the file has changes not yet committed" output_says "changes not yet committed"
check "view opens it at the first decision not decided there" opened_in_idea "$REPOSITORY --line 7 $OQ2_ON_MAIN"
check "view commits nothing" test "$(in_repository rev-parse main)" = "$HEAD_BEFORE_VIEW"
check "view leaves QUESTIONS.md as it was" test "$(questions)" = "$QUESTIONS_BEFORE_VIEW"
sed -i.bak 's/^### D3. A read says its count$/### D3. A read says its count · Decided 2026-11-29/' "$OQ2_ON_MAIN"
rm -f "$OQ2_ON_MAIN.bak" "$SANDBOX/opened-in-idea"
IDEA_RUNNING=true succeeds "view when every decision is decided" view oq2
check "view opens at the top when every decision is decided" opened_in_idea "$REPOSITORY --line 1 $OQ2_ON_MAIN"
check "view says every decision is decided" output_says "every decision is decided"
rm -f "$SANDBOX/opened-in-idea"
succeeds "start of a one-line OQ" start oq1 "worker"
IDEA_RUNNING=true succeeds "view of an OQ with no file" view oq1
check "view says the OQ has no file" output_says "OQ1 has no file"
check "view prints the OQ's line" output_says "Make an act say who asked"
check "view of an OQ with no file opens nothing" test ! -e "$SANDBOX/opened-in-idea"
refuses "view of an OQ with neither a line nor a file is refused" "OQ9" view oq9
refuses "view of something that is not a decision is refused" "D<k>" view oq2 second

echo "survey"
new_repository
succeeds "survey takes the next number" survey "new-topic-refused" "a new spelling | refused | OQ1"
check "survey prints the file to write" output_says "working-docs/examples/survey/02-new-topic-refused.velle"
check "survey writes the README row" grep -qF '| `02-new-topic-refused` | a new spelling | refused | OQ1 |' "$REPOSITORY/working-docs/examples/survey/README.md"
succeeds "survey --number shares a number" survey --number 02 "new-topic-workaround" "what an author writes today | passes | OQ1"
check "the shared number is used" output_says "02-new-topic-workaround.velle"
succeeds "the next survey takes the next number" survey "third-topic-accepted" "another | passes | OQ1"
check "the number after 02 is 03" output_says "03-third-topic-accepted.velle"
succeeds "survey --replace rewrites a row" survey --replace "01-old-refused" "an old spelling | refused | OQ1"
check "the row names its new OQ" grep -qF '| `01-old-refused` | an old spelling | refused | OQ1 |' "$REPOSITORY/working-docs/examples/survey/README.md"
check "the row is not doubled" test "$(grep -c '01-old-refused' "$REPOSITORY/working-docs/examples/survey/README.md")" = "1"
refuses "survey --replace of a file with no row is refused" "no row" survey --replace "09-none-refused" "a | b | OQ1"
refuses "the same survey name twice is refused" "already has a row" survey --number 02 "new-topic-refused" "again | refused | OQ1"

echo "reorganise"
new_repository
REORGANISED="$REPOSITORY/.git/work/reorganise/QUESTIONS.md"
succeeds "reorganise begin holds the file" reorganise begin "a tidy of the sections"
check "reorganise begin prints the copy to edit" output_says "$REORGANISED"
refuses "another write is refused meanwhile" "held for a reorganisation" open --no-decision "acts" "A line"
sed -i.bak 's/^## Reads$/## Reads and stores/' "$REORGANISED"
rm "$REORGANISED.bak"
succeeds "reorganise done commits the edit" reorganise done "QUESTIONS.md: Reads is renamed"
check "the edit is committed" test "$(in_repository log -1 --format=%s)" = "QUESTIONS.md: Reads is renamed"
succeeds "writes go through again" open --no-decision "reads and stores" "A line"
check "the checkout of main has the edit" questions_say "## Reads and stores"
succeeds "reorganise begin again" reorganise begin "a mistake"
echo "rubbish" >> "$REORGANISED"
succeeds "reorganise drop discards the edit" reorganise drop
check "the dropped edit is gone" questions_do_not_say "rubbish"

echo "a task, with no OQ"
new_repository
refuses "a task name in capitals is refused" "task name" start Fix-It "first session"
refuses "a task name that looks like an OQ is refused" "may not begin like an OQ" start oq3-fix "first session"
refuses "a task may not take a branch the script uses" "uses itself" start verified "first session"
refuses "a task has no design conversation" "no design conversation" start fix-message --discuss "first session"
QUESTIONS_BEFORE=$(questions)
MAIN_BEFORE=$(in_repository rev-parse main)
succeeds "start takes a task" start fix-message "first session"
check "start prints the task's worktree" output_says "$(worktree_of fix-message)"
check "the task's branch carries its name" in_repository show-ref --verify -q refs/heads/fix-message
check "a task commits nothing on main" test "$(in_repository rev-parse main)" = "$MAIN_BEFORE"
check "a task leaves QUESTIONS.md alone" test "$(questions)" = "$QUESTIONS_BEFORE"
refuses "a second start of a held task is refused" "is held" start fix-message "second session"
check "the refusal names the holder" output_says "first session"
succeeds "status" status
check "status lists the task" output_says "fix-message  since 2026-11-28  first session"
echo "fixed" > "$(worktree_of fix-message)/compiler/Message.kt"
commit_in "$(worktree_of fix-message)" "The message is fixed"
refuses "a task is never settled" "never settled" finish fix-message -m "the message reads well" --settled "| OQ1 — x | y |"
succeeds "finish merges the task" finish fix-message -m "the message reads well"
check "the merge commit names the task" test "$(in_repository log -1 --format=%s)" = "Merge fix-message: the message reads well"
check "the task's code is in the checkout of main" test -f "$REPOSITORY/compiler/Message.kt"
check "the checkout of main is clean" test -z "$(in_repository status --porcelain)"
check "the task's branch is deleted" test -z "$(in_repository branch --list fix-message)"
check "the task's worktree is removed" test ! -d "$(worktree_of fix-message)"
check "the merge is pushed" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
succeeds "status after the task" status
check "no task is held" test "$(echo "$OUTPUT" | grep -A1 'Tasks being built' | tail -1)" = "  none"
succeeds "start another task" start tidy-names "second session"
succeeds "release gives the task back" release tidy-names
check "release keeps the task's branch" in_repository show-ref --verify -q refs/heads/tidy-names
succeeds "resume takes the task again" resume tidy-names
check "resume prints the worktree" output_says "$(worktree_of tidy-names)"
succeeds "finish of a task that changed nothing" finish tidy-names -m "nothing"
check "it says nothing was merged" output_says "nothing was merged"
check "the empty task's branch is deleted" test -z "$(in_repository branch --list tidy-names)"
SLOW_TESTS=true succeeds "a passing run" test
succeeds "start a task to fail" start break-things "worker"
echo "broken" > "$(worktree_of break-things)/compiler/Broken.kt"
commit_in "$(worktree_of break-things)" "Broken"
succeeds "finish" finish break-things -m "things break"
SLOW_TESTS=false succeeds "a failing run" test
succeeds "status after the failure" status
check "status names the task merged since the last pass" output_says "merged since: break-things"

echo "the files of an investigation, uncommitted in the main checkout"
new_repository
echo "-- a probe" > "$REPOSITORY/working-docs/probe.velle"
echo "changed by Dave" >> "$REPOSITORY/compiler/Compiler.kt"
succeeds "open works beside uncommitted files" open --no-decision "acts" "A line opened during an investigation"
succeeds "start a task" start add-reads "worker"
echo "reads" > "$(worktree_of add-reads)/compiler/Reads.kt"
commit_in "$(worktree_of add-reads)" "Reads"
succeeds "finish merges beside uncommitted files" finish add-reads -m "reads"
check "the probe is still uncommitted" test "$(in_repository status --porcelain -- working-docs/probe.velle)" = "?? working-docs/probe.velle"
check "Dave's change is still uncommitted" test "$(in_repository status --porcelain -- compiler/Compiler.kt)" = " M compiler/Compiler.kt"
check "the merged code is in the checkout" test -f "$REPOSITORY/compiler/Reads.kt"
check "the merge committed neither" test -z "$(in_repository diff --name-only main^1 main -- working-docs/probe.velle compiler/Compiler.kt)"
succeeds "start a task that changes Dave's file" start change-compiler "worker"
echo "changed by the task" > "$(worktree_of change-compiler)/compiler/Compiler.kt"
commit_in "$(worktree_of change-compiler)" "The compiler changes"
MAIN_BEFORE=$(in_repository rev-parse main)
refuses "finish refuses a branch that changes an uncommitted file" "ask Dave whether to commit them" finish change-compiler -m "the compiler"
check "the refusal names the file" output_says "compiler/Compiler.kt"
check "main did not move" test "$(in_repository rev-parse main)" = "$MAIN_BEFORE"
check "Dave's change is untouched" grep -q "changed by Dave" "$REPOSITORY/compiler/Compiler.kt"

echo "the main checkout on another branch"
new_repository
in_repository checkout -q -b daves-branch
echo "investigating" > "$REPOSITORY/compiler/Investigation.kt"
succeeds "open works with the main checkout on another branch" open --no-decision "acts" "A line opened from a branch"
check "the line is on main" sh -c "git -C '$REPOSITORY' show main:working-docs/QUESTIONS.md | grep -qF 'A line opened from a branch'"
check "the main checkout stays on its branch" test "$(in_repository symbolic-ref --short HEAD)" = "daves-branch"
succeeds "start an OQ" start oq2 "worker"
echo "# OQ2 — Decide what a read returns, rewritten" > "$REPOSITORY/working-docs/questions/OQ2-second.md"
succeeds "share takes the OQ's file from the main checkout" share oq2
check "main has the file as the main checkout has it" sh -c "git -C '$REPOSITORY' show main:working-docs/questions/OQ2-second.md | grep -qF 'rewritten'"
echo "reads" > "$(worktree_of oq2)/compiler/Reads.kt"
commit_in "$(worktree_of oq2)" "Reads"
succeeds "finish merges into main" finish oq2 -m "reads" --settled "| OQ2 — what a read returns | Reference §22 |"
check "main has the merge" test "$(in_repository log -1 --format=%s main)" = "Merge OQ2: reads"
check "main has the code" in_repository cat-file -e main:compiler/Reads.kt
check "the main checkout's branch did not gain the code" test ! -e "$REPOSITORY/compiler/Reads.kt"
check "the main checkout is still on its branch" test "$(in_repository symbolic-ref --short HEAD)" = "daves-branch"
check "the investigation is untouched" test "$(in_repository status --porcelain -- compiler/Investigation.kt)" = "?? compiler/Investigation.kt"
check "main is pushed" test "$(in_repository rev-parse main)" = "$(in_repository rev-parse origin/main)"
rm "$REPOSITORY/compiler/Investigation.kt"
in_repository checkout -q main
check "a checkout of main afterwards has the merge" test -f "$REPOSITORY/compiler/Reads.kt"

echo "the slow tests"
new_repository
SLOW_TESTS=true succeeds "a passing run" test
check "verified points at main" test "$(in_repository rev-parse verified)" = "$(in_repository rev-parse main)"
check "verified is pushed" test "$(in_repository rev-parse verified)" = "$(in_repository rev-parse origin/verified)"
succeeds "start a build" start oq1 "worker"
echo "built" > "$(worktree_of oq1)/compiler/Acts.kt"
commit_in "$(worktree_of oq1)" "Acts say who asked"
succeeds "finish" finish oq1 -m "an act says who asked"
VERIFIED_BEFORE=$(in_repository rev-parse verified)
SLOW_TESTS=false succeeds "a failing run is not an error of the command" test
check "verified stays on a failure" test "$(in_repository rev-parse verified)" = "$VERIFIED_BEFORE"
succeeds "status after the failure" status
check "status says the run failed" output_says "last run: failed"
check "status names the merges since the last pass" output_says "merged since: OQ1"
check "status says the generated files are older" output_says "older than the compiler"
SLOW_TESTS=false succeeds "the same commit is not run twice" test
check "it says the commit already failed" output_says "has already failed"
succeeds "a failed run does not stop start" start oq2 "worker"
echo "fixed" > "$(worktree_of oq2)/compiler/Fix.kt"
commit_in "$(worktree_of oq2)" "The fix"
succeeds "a failed run does not stop finish" finish oq2 -m "the fix"
SLOW_TESTS='mkdir -p examples/acts/output && echo generated > examples/acts/output/Generated.kt' succeeds "a passing run that regenerates output" test
check "the regenerated output is committed to main" test -f "$REPOSITORY/examples/acts/output/Generated.kt"
check "the commit names the OQs merged since the last pass" test "$(in_repository log -1 --format=%s)" = "Examples regenerated after OQ1, OQ2"
check "verified is the commit with the regenerated output" test "$(in_repository rev-parse verified)" = "$(in_repository rev-parse main)"
succeeds "status after the pass" status
check "nothing is merged since the last pass" output_says "merged since: nothing"

echo "a run asked for during a run"
new_repository
(SLOW_TESTS='sleep 3' work test > "$SANDBOX/first-run") &
sleep 1
succeeds "a second test during a run only asks" test
check "it says a run is going" output_says "Another run is asked for"
succeeds "status during the run" status
check "status says the tests are running" output_says "running on"
wait
check "the first run finished and passed" grep -q "passed" "$SANDBOX/first-run"
check "the request is used up" test ! -e "$REPOSITORY/.git/work/test-requested"

echo
if [ "$FAILED_CHECKS" -eq 0 ]; then
  echo "Every check passed."
else
  echo "$FAILED_CHECKS checks failed."
  exit 1
fi
