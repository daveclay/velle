# Refinement map: enrollment

The map took 12 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Student

Student has 3 refinements. 3 pairs are not settled.

### Hierarchy

- Overloaded
- Untagged
- Honors

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| Overloaded | Untagged | Not settled: whether Overloaded and Untagged can overlap is not settled; whether Overloaded is always an Untagged is not settled; whether Untagged is always an Overloaded is not settled; whether a record can be in neither is not settled. | Not settled, Overloaded and Untagged together: no clash found, but the tableau did not reason about: this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records)<br>Not settled, Overloaded outside Untagged: no clash found, but the tableau did not reason about: not this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records)<br>Not settled, Untagged outside Overloaded: no clash found, but the tableau did not reason about: this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records)<br>Not settled, outside both: no clash found, but the tableau did not reason about: not this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records) |
| Overloaded | Honors | Not settled: whether Overloaded and Honors can overlap is not settled; whether Overloaded is always a Honors is not settled; whether Honors is always an Overloaded is not settled; whether a record can be in neither is not settled. | Not settled, Overloaded and Honors together: no clash found, but the tableau did not reason about: this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not resolved: 'tags' is a collection of values, not of records)<br>Not settled, Overloaded outside Honors: no clash found, but the tableau did not reason about: not this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not resolved: 'tags' is a collection of values, not of records)<br>Not settled, Honors outside Overloaded: no clash found, but the tableau did not reason about: this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not resolved: 'tags' is a collection of values, not of records)<br>Not settled, outside both: no clash found, but the tableau did not reason about: not this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not resolved: 'tags' is a collection of values, not of records) |
| Untagged | Honors | Not settled: whether Untagged and Honors can overlap is not settled; whether Untagged is always a Honors is not settled; whether Honors is always an Untagged is not settled; whether a record can be in neither is not settled. | Not settled, Untagged and Honors together: no clash found, but the tableau did not reason about: this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records); this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not...<br>Not settled, Untagged outside Honors: no clash found, but the tableau did not reason about: this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records); not this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is...<br>Not settled, Honors outside Untagged: no clash found, but the tableau did not reason about: this is Honors (the definition of Honors could not be read: operator 'contains' on a part that is not resolved: 'tags' is a collection of values, not of records); not this is Untagged (the definition of Untagged could...<br>Not settled, outside both: no clash found, but the tableau did not reason about: not this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records); not this is Honors (the definition of Honors could not be read: operator 'contains' on a part that... |

### Diagram

```mermaid
graph TD
  Overloaded["Overloaded"]
  Untagged["Untagged"]
  Honors["Honors"]
```

## Course

Course has 2 refinements. 1 pair is not settled.

### Hierarchy

- ShortCourse
- EarlyCourse

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ShortCourse | EarlyCourse | Not settled: whether ShortCourse and EarlyCourse can overlap is not settled; ShortCourse can be outside EarlyCourse, as shown; whether EarlyCourse is always a ShortCourse is not settled; a record can be in neither, as shown. | Not settled, ShortCourse and EarlyCourse together: no clash found, but the tableau did not reason about: this.startsAt < "09:00"<br>Shown possible, ShortCourse outside EarlyCourse: a checked example of 1 record (Course)<br>Not settled, EarlyCourse outside ShortCourse: no clash found, but the tableau did not reason about: this.startsAt < "09:00"<br>Shown possible, outside both: a checked example of 1 record (Course)<br>Example, ShortCourse outside EarlyCourse: #0 Course (this): title="text 1", capacity=0, term=0 days, code="text 2", startsAt=none, syllabus="text 3" |

### Diagram

```mermaid
graph TD
  ShortCourse["ShortCourse"]
  EarlyCourse["EarlyCourse"]
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 2 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `Course.capacity >= 0` (id 1000000).
  - the act Course: the prohibitions about Course give capacity >= 0
  - no rule writes Course.capacity

## Relationships that the rules make stronger

The facts change no relationship.
