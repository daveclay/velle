# Velle

Velle is a language intended to describe a system that is agnostic to how the system is executed at runtime.


Velle captures the conversation between a product owner and an engineer. Reading a Velle spec describes the business concepts and rules of the system.

It documents a system's business rules in an intuitive, expressive syntax, and provides the ability to validate them with proofs. It intentionally avoids traditional code structures and syntax. Traditional code requires the engineer to translate business domain problems into the domain of running on a digital computer with functions, variables, stack frames and memory.

"Compiling" Velle runs a validator proof on the business rules and generates an executable runtime, executable specifications, and design artifacts and diagrams. The generated runtime provides a typed API that the engineer owns, used to bind the Velle runtime within a traditional runtime - e.g REST API with a PostgreSQL db.

Velle enforces business concepts and rules at a higher layer of abstraction, while letting existing languages and frameworks implement lower layer details.

This wiki is published from the `wiki/` folder of the [repository](https://github.com/daveclay/velle); edit it there, not here, or the next publish overwrites the change.

## The Velle Language Reference

One page per numbered section. Every document, spec comment, and validator diagnostic cites a section as "Reference §N".

- [[§1 Principles|Reference-01-Principles]]
- [[§2 Philosophy|Reference-02-Philosophy]]
- [[§3 shape|Reference-03-shape]]
- [[§4 State and commits|Reference-04-State-and-commits]]
- [[§5 Scalars|Reference-05-Scalars]]
- [[§6 Relationships (one, many)|Reference-06-Relationships]]
- [[§7 Derived properties|Reference-07-Derived-properties]]
- [[§8 Refinements (where)|Reference-08-Refinements]]
- [[§9 Composing refinements (and, or)|Reference-09-Composing-refinements]]
- [[§10 Predicate expressions|Reference-10-Predicate-expressions]]
- [[§11 rule ... when ... on ...|Reference-11-rule-when-on]]
- [[§12 Assignment (mutation in place)|Reference-12-Assignment]]
- [[§13 Exit triggers (when leaving)|Reference-13-Exit-triggers]]
- [[§14 for|Reference-14-for]]
- [[§15 then|Reference-15-then]]
- [[§16 Sweeps: rules fire per record|Reference-16-Sweeps]]
- [[§17 Schedule triggers (on <schedule>)|Reference-17-Schedule-triggers]]
- [[§18 Run-once guards|Reference-18-Run-once-guards]]
- [[§19 Self-referential folds and tolerates|Reference-19-Self-referential-folds-and-tolerates]]
- [[§20 State-change patterns|Reference-20-State-change-patterns]]
- [[§21 Constraints (never, requires)|Reference-21-never]]
- [[§22 Open / unresolved|Reference-22-Open-unresolved]]

## Normative documents

Cited by bare name (`checks.md`, `evaluation.md`) throughout the Reference and the code.

- [[grammar|grammar]] — The whole-language grammar, settled and normative
- [[evaluation|evaluation]] — The operational semantics of a transpiled system, in execution order
- [[checks|checks]] — Every check the v0 validator runs, one entry each
- [[diagnostics|diagnostics]] — What the compiler says for each refused spelling, generated from the specs that draw it
- [[patterns|patterns]] — Worked spellings the normative documents cite
- [[testgen|testgen]] — How executable specifications are generated from a spec
- [[diagrams|diagrams]] — The design artifacts derived from a spec and the projection principle behind them
- [[singular_references|singular_references]] — The `(Shape for expr)` query form and when its claim holds
- [[GLOSSARY|GLOSSARY]] — Coined terms, one line each, with the pointer that defines them

## Guides

Walkthroughs that gather what the Reference and the normative documents settle, in the order an author meets it.

- [[Authorization|Authorization]] — who may commit an act and who may see a record: the actor, role gates, data-driven constraints, visibility, the generated surface, and how it compares with role-based access control
- [[Concurrency|Concurrency]] — what runs together and what takes turns: the queue keys the compiler derives from the spec, a value two records may not share, the warning when a commit would hold up a whole shape, scheduled rules, what a read sees, and what the store does with it
- [[Act API|Act-API]] — the generated Kotlin an engineer's code calls to commit an act: the input class, nested parts, references to records on the books and to new ones, the commit function and what it refuses, and the tick of a schedule
- [[Read API|Read-API]] — the generated Kotlin that reads records back: references, reads by key, typed queries, and what a read remembers
- [[Extension types|Extension-types]] — a scalar type an engineer adds in Kotlin and a spec names like `Date`: using one, writing one capability by capability, and the piece a store needs to hold it
- [[Extension functions|Extension-functions]] — a function an engineer adds in Kotlin and a spec calls like `abs`: calling one, writing one against the capabilities a type implements, and how Velle's own functions are written the same way
- [[Store API|Store-API]] — the contract between a running system and the database that holds its records: connecting a store, the reads and the commit a store must get right, and the one read it may narrow to make a sweep faster
- [[The SQL store|SQL-store]] — the store Velle ships for SQLite and PostgreSQL: connecting it, the tables and columns it creates from a spec, what the database enforces, your own SQL beside it, and what is yours to do when the spec changes
- [[Serving a system|Serving-a-system]] — a spec behind REST and GraphQL on Spring Boot over PostgreSQL by declaring one bean: the endpoints, the schema, the JSON an act's input takes, who is calling, the schedules, and the console
- [[Using a system from an AI chat|AI-chat]] — reading the records and committing the acts of a running system from a chat client such as Claude: connecting it, a conversation with the billing system, what the assistant can and cannot do, and acting as yourself
- [[Setting up a design session|Design-session-setup]] — what runs on whose machine in a design session, and how to set it up: building the skill and putting it into an assistant that runs commands, building the authoring MCP server and connecting an assistant that cannot, checking each works, and what to do when one does not
- [[Running a design session|Design-session]] — writing a spec with an AI assistant that reads each change back in the compiler's own sentences: a session on the billing spec, running an example, the commands, a team's own best practices, and what the assistant never does
- [[The API layer|API-layer]] — how that is built, class by class: the operations in `apis/json`, the GraphQL schema from the model, the Spring Boot starter's beans, one request end to end, and how to replace a transport, a store, or the identity
- [[Comparing specs|Comparing-specs]] — reading two versions of a spec and saying what changed in the spec's own names: what was edited, what that changes elsewhere, what it does to a record like the ones the system keeps, and where in the spec each sentence comes from
- [[Best practices|Best-practices]] — spellings that keep a spec readable: naming the parts of a long condition in a rule or a constraint as refinements, and when a condition can stay inline

## Implementation notes

How the compiler is built, as opposed to what the language means or how to use it. Read by someone working on the compiler.

- [[How Velle is translated for the solver|Translation-for-the-solver]]: how a condition and a rule body become formulas for the SMT solver, what each type becomes, what the translation cannot follow, and worked examples in SMT-LIB
- [[Calling the solver|Calling-the-solver]]: how Z3 is carried, started, and limited, a fresh solver for every question, the three answers and how each reaches a diagnostic, and which checks ask the solver

## Working notes

- [[Velle UI|Velle-UI]] — notes toward a declarative UI layer
- [[Personal notes|Intro]] — why Velle exists, in Dave's words: engineering over code, and the language as a philosophy of building systems
- Open design questions and work items live in the repository under `working-docs/`, not in this wiki.
