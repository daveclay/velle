# OQ237 — Does a condition's own `is` test let what the condition governs read the shape it shows?

**Status:** opened 2026-11-27 while building OQ225. Investigated 2026-11-28 against HEAD `3d56eb3`. D1 decided, build pending (§3). One work item.

**In plain terms:** a comment is about a post or a photo. The author declares "a post comment is a comment about a post" and then, inside that declaration, reads the post's body. The compiler refuses, saying the comment might be about a photo. The author has to ask "is it a post?" a second time and supply a value for the case that cannot happen.

**See:** Reference §10 "A membership test also narrows" (says where an `is` test counts: the rest of its `and` chain and an `if` branch) · Reference §8 "What the compiler checks" (says a refinement's own `is some` condition counts for its properties) · Reference §9 (reading a union's separately declared fields) · `checks.md` F1 and V11 (the two checks involved) · `examples/gallery/gallery.velle` (declares `PostComment = Comment where target is Post`) · Reference §10 "Reaching through relationships" (a test counts for the record it was written on; D1 keeps to it inside a filter)

---

## 1. What runs today

Two words used below. To **narrow** is the Reference's word (§10): after `target is Post` holds, `target` is read as a `Post`. A condition **governs** a read when the read only happens for records the condition holds on: the properties of a refinement, the body of a rule, and any refinement, rule, or `never` written over that refinement.

The compiler keeps two kinds of fact from a test. They are treated differently today.

**Presence, `owner is some`: the condition's own test counts for what it governs.** Reference §8, "What the compiler checks", says so for a refinement's properties: "the refinement's own condition counts, so `Ticket where closedBy is some` may declare `closer: one Agent = closedBy`". Rule PromoteReferrer in `examples/loyalty/loyalty.velle` is written `when (QualifiedPurchase where member.referrer is some)` and its body reads `member.referrer.tier` with a plain dot.

**Shape, `target is Post`: the condition's own test counts only inside the condition's own `and` chain.** Everything the condition governs is refused the read. The cases, each a file under `working-docs/examples/survey/`, all compiled against HEAD:

| Label | File | What it spells | Result |
|---|---|---|---|
| C1 | `68-condition-is-test-body-refused.velle` | a property of `PostComment = Comment where target is Post` reads `target.body` | F1 |
| C2 | `68-condition-is-test-rule-body-refused.velle` | the body of `rule QuotePost when PostComment` reads `target.body` | F1 |
| C3 | `68-condition-is-test-inline-where-body-refused.velle` | the body of `rule QuotePost when (Comment where target is Post)` reads `target.body` | F1 |
| C4 | `68-condition-is-test-refinement-over-it-refused.velle` | `EmptyPostComment = PostComment where target.body == ""` | F1 |
| C5 | `68-condition-is-test-never-over-it-refused.velle` | `never (PostComment where target.body == "")` | F1 |
| C6 | `68-condition-is-not-test-body-refused.velle` | a property of `Comment where target is not Photo` reads `target.body` | F1 |
| C7 | `68-condition-this-is-test-body-refused.velle` | a property of `Content where this is Post` reads `body` | F1 |
| C8 | `68-condition-is-refinement-test-body-refused.velle` | a property of `Comment where target is WrittenPost` reads `target.shout`, a property of the refinement `WrittenPost` | F1 |
| C9 | `68-condition-is-test-body-workaround.velle` | C1 with `if target is Post then target.body else ""` | validates |

The F1 message for C1 to C6 is "'body' is declared on 'Post' separately, so it is not a member of 'Content'; read it after narrowing, 'if target is Post then target.body else ...'". For C8 it is "'shout' is not a member of 'Post'".

The `never` in `examples/gallery/gallery.velle`, `never (Comment where target is Post and target.author == author)`, validates, because the read is in the same `and` chain as the test. C5 moves the test into a named refinement and is refused.

The compiler is half way there already. The part that works out the type of an expression, `narrowingOf(scope)` in `compiler/src/main/kotlin/velle/ExprTypes.kt`, already carries what a refinement's or a rule's own condition shows, shape tests included. The part that resolves a name to a declaration, F1, reads only the tests of the `and` chain or `if` branch around the read (`scopeByNarrowedPath` in `compiler/src/main/kotlin/velle/Validator.kt`, `ScopeRules` in `compiler/src/main/kotlin/velle/spec/Scopes.kt`). So F1 refuses before the type reading is asked.

## 2. What to decide

### D1. A condition's own `is` test counts for everything the condition governs · Decided 2026-11-28

Does a refinement's or a rule's own `is` test let its properties, its body, and every refinement, rule, and `never` written over it read the shape the test shows, the way its own `is some` test already lets them read through an optional field?

Recommendation: yes, for all of C1 to C8. A test that shows nothing today, such as one side of an `or`, keeps showing nothing. The condition's test counts for the condition's own record only: inside a filter in the body, a bare `target` is the filter's record's, and the test says nothing of it (`compiler/src/test/kotlin/velle/TestOnAnotherRecordTest.kt` pins this for `is some` today).

The spec, from `working-docs/examples/survey/68-condition-is-test-body-refused.velle` and `68-condition-is-test-rule-body-refused.velle`, as it would read under a yes:

```velle
act Post { body: text }                  -- a post has a body

act Photo { caption: text }              -- a photo has a caption and no body

shape Content = Post or Photo            -- a static union: a record of Content is a Post or a Photo

act Comment { target: one Content }      -- a comment points at a post or a photo

shape PostComment = Comment where target is Post {   -- every PostComment's target is a Post
    quoted: text = target.body           -- today: F1, 'body' is not a member of 'Content'.
                                         -- under D1: target is read as a Post, so body resolves
}

shape Quote {                            -- a record the rule below creates
    of: one Comment
    words: text
}

rule QuotePost when PostComment {        -- fires once per comment that is a PostComment
    Quote from { of: this, words: target.body }   -- today: F1. under D1: accepted, as above
}

never (PostComment where target.body == "")       -- today: F1. under D1: accepted, a refusal of
                                                  -- a comment on a post with an empty body
```

What the author writes today instead, from `working-docs/examples/survey/68-condition-is-test-body-workaround.velle`, against the same four declarations:

```velle
shape PostComment = Comment where target is Post {   -- the test, once
    quoted: text = if target is Post                 -- the same test a second time
                   then target.body                  -- narrowed by the `if`, so body resolves
                   else ""                           -- a value for a comment that is not about a
                                                     -- post, which no PostComment is; never read
}
```

**If we do it**

- Pro: the `else ""` goes away. Today the spec states a value for a case that cannot occur. That leans on "a design in which a wrong state cannot be represented beats one in which it is checked".
- Pro: one rule for both kinds of test. `is some` and `is Post` would count in the same places, so Reference §8 and §10 say one thing and not two.
- Pro: a named refinement becomes usable as the place a shape test is written once. `never (PostComment where ...)` and `rule ... when PostComment` read as the product owner says them.
- Pro: the refusal is not protecting a meaning. C1 to C8 each have one defined meaning, and the design principle is that the compiler errors when a statement's meaning is undefined.
- Con: a read no longer shows its own test. `target.body` in a rule body is licensed by a condition that may be declared elsewhere in the file. Presence already works this way.
- Con: changing a refinement's condition can now break reads in every rule, refinement, and `never` over it. The compiler reports each as F1, so nothing breaks silently.
- Con: whether a rule's body can run after another rule of the same commit assigned the tested field is not pinned by any test, for presence or for shape. It is the work item in §4.

**If we don't**

- Pro: every read of a separately declared field has its test in the same expression.
- Con: the workaround stays, with its invented `else` value, in every property and every rule body over such a refinement.
- Con: `is some` and `is Post` keep different rules, and Reference §10 has to say that a shape test does not reach what the presence test beside it reaches.
- Con: a `never` over a named refinement cannot read what the same `never` reads when the test is written inline (C5 against the one in `examples/gallery/gallery.velle`).

No statement is left with nothing to meet a requirement: D1 accepts more and requires nothing new.

#### Proposed changes

- `compiler/src/main/kotlin/velle/spec/Scopes.kt` and `compiler/src/main/kotlin/velle/Validator.kt`: a scope over a refinement, or over a rule's condition, starts with what the condition's own `is` tests show, so F1 resolves `target.body` in C1 to C8.
- A test per case C1 to C8 in the compiler's test suite, one that an `or` condition, `Comment where target is Post or pinned`, still shows nothing, and one that `PostThread = Thread where target is Post { emptyQuotes: integer = count(comments where target.body == "") }`, with `target: one Content` on both `Thread` and `Comment`, is still refused under F1.
- `wiki/Reference/Reference-10-Predicate-expressions.md`, "A membership test also narrows": gains that a refinement's or a rule's own test counts for what it governs.
- `wiki/Reference/Reference-08-Refinements.md`, "What the compiler checks": the sentence on the refinement's own condition names the shape test beside `is some`.
- `wiki/Normative/checks.md`, F1 and V11: the same.
- `examples/gallery/gallery.velle`: `PostComment` gains a property that reads `target.body`, and the generated output is regenerated.
- `working-docs/examples/survey/`: the nine `68-` files and their README rows are deleted when the build lands.

**Decided:** yes, 2026-11-28.

## 3. The build

In build order, from D1's "Proposed changes":

1. Tests first, in a new `compiler/src/test/kotlin/velle/ConditionShapeTestTest.kt`: one per case C1 to C8, each failing with F1 today; one that `Comment where target is Post or pinned` still shows nothing; one that a filter inside a `PostThread` property still draws F1 for the filter record's `target.body`.
2. `compiler/src/main/kotlin/velle/spec/Scopes.kt` and `compiler/src/main/kotlin/velle/Validator.kt`: a scope over a refinement or a rule's condition starts with what the condition's own `is` tests show.
3. `examples/gallery/gallery.velle`: `PostComment` gains a property that reads `target.body`. Every example's output is regenerated.
4. `wiki/Reference/Reference-10-Predicate-expressions.md` "A membership test also narrows", `wiki/Reference/Reference-08-Refinements.md` "What the compiler checks", and `wiki/Normative/checks.md` F1 and V11.
5. The work item in §4, as a test.
6. The settling commit: the nine `68-` survey files and their README rows are deleted (C1 to C8 are pinned by step 1, C9 is the workaround the settled spelling replaces), the settled row is added, and this file is deleted.

## 4. Work items

- [ ] Pin with a test whether a rule's body can run after another rule of the same commit has assigned the field its condition tested, for `is some` today (`rule PromoteReferrer` in `examples/loyalty/loyalty.velle` is the shape of it) and for `is Post` under D1.
