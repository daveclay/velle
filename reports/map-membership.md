# Refinement map: membership

The map took 793 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Member

Member has 7 refinements (1 of them empty). 1 refinement is always a case of another, 14 pairs partly overlap.

### Hierarchy

- ActiveMember
- Delinquent
  - DeepDelinquent
- ChronicDelinquent
- MemberWithDisputedCharge
- LateEscalatedMember

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ActiveMember | Delinquent | ActiveMember and Delinquent partly overlap. | Shown possible, ActiveMember and Delinquent together: a checked example of 1 record (Member)<br>Shown possible, ActiveMember outside Delinquent: a checked example of 1 record (Member)<br>Shown possible, Delinquent outside ActiveMember: a checked example of 1 record (Member)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ActiveMember and Delinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none |
| ActiveMember | DeepDelinquent | ActiveMember and DeepDelinquent partly overlap. | Shown possible, ActiveMember and DeepDelinquent together: a checked example of 1 record (Member)<br>Shown possible, ActiveMember outside DeepDelinquent: a checked example of 1 record (Member)<br>Shown possible, DeepDelinquent outside ActiveMember: a checked example of 1 record (Member)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ActiveMember and DeepDelinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-101, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none |
| ActiveMember | ChronicDelinquent | ActiveMember and ChronicDelinquent partly overlap. | Shown possible, ActiveMember and ChronicDelinquent together: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, ActiveMember outside ChronicDelinquent: a checked example of 1 record (Member)<br>Shown possible, ChronicDelinquent outside ActiveMember: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ActiveMember and ChronicDelinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 DelinquencyFlag (a DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #2 DelinquencyFlag (a second DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #3 DelinquencyFlag (a third Delinquency... |
| ActiveMember | MemberWithDisputedCharge | ActiveMember and MemberWithDisputedCharge partly overlap. | Shown possible, ActiveMember and MemberWithDisputedCharge together: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, ActiveMember outside MemberWithDisputedCharge: a checked example of 1 record (Member)<br>Shown possible, MemberWithDisputedCharge outside ActiveMember: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ActiveMember and MemberWithDisputedCharge together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Charge (a Charge of this): amount=0, reference="text 3", requestedOn=202... |
| ActiveMember | LateEscalatedMember | ActiveMember and LateEscalatedMember partly overlap. | Shown possible, ActiveMember and LateEscalatedMember together: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, ActiveMember outside LateEscalatedMember: a checked example of 1 record (Member)<br>Shown possible, LateEscalatedMember outside ActiveMember: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ActiveMember and LateEscalatedMember together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Escalation (an Escalation of a Ticket of this): raisedOn=1970-01-02, tic... |
| Delinquent | DeepDelinquent | DeepDelinquent is always a Delinquent, and strictly so: some Delinquent is not a DeepDelinquent. | Shown possible, Delinquent and DeepDelinquent together: a checked example of 1 record (Member)<br>Shown possible, Delinquent outside DeepDelinquent: a checked example of 1 record (Member)<br>Proven impossible, DeepDelinquent outside Delinquent: this.balance < -100 (from part 1, through the definition of DeepDelinquent) and this.balance >= 0 (from part 2, through the negation of the definition of Delinquent) cannot both hold, because together they need this.b...<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, Delinquent and DeepDelinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-101, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none |
| Delinquent | ChronicDelinquent | Delinquent and ChronicDelinquent partly overlap. | Shown possible, Delinquent and ChronicDelinquent together: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, Delinquent outside ChronicDelinquent: a checked example of 1 record (Member)<br>Shown possible, ChronicDelinquent outside Delinquent: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, Delinquent and ChronicDelinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 DelinquencyFlag (a DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #2 DelinquencyFlag (a second DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #3 DelinquencyFlag (a third Delinquenc... |
| Delinquent | MemberWithDisputedCharge | Delinquent and MemberWithDisputedCharge partly overlap. | Shown possible, Delinquent and MemberWithDisputedCharge together: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, Delinquent outside MemberWithDisputedCharge: a checked example of 1 record (Member)<br>Shown possible, MemberWithDisputedCharge outside Delinquent: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, Delinquent and MemberWithDisputedCharge together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Charge (a Charge of this): amount=0, reference="text 3", requestedOn=20... |
| Delinquent | LateEscalatedMember | Delinquent and LateEscalatedMember partly overlap. | Shown possible, Delinquent and LateEscalatedMember together: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, Delinquent outside LateEscalatedMember: a checked example of 1 record (Member)<br>Shown possible, LateEscalatedMember outside Delinquent: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, Delinquent and LateEscalatedMember together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Escalation (an Escalation of a Ticket of this): raisedOn=1970-01-02, ti... |
| DeepDelinquent | ChronicDelinquent | DeepDelinquent and ChronicDelinquent partly overlap. | Shown possible, DeepDelinquent and ChronicDelinquent together: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, DeepDelinquent outside ChronicDelinquent: a checked example of 1 record (Member)<br>Shown possible, ChronicDelinquent outside DeepDelinquent: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, DeepDelinquent and ChronicDelinquent together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-101, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 DelinquencyFlag (a DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #2 DelinquencyFlag (a second DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #3 DelinquencyFlag (a third Delinque... |
| DeepDelinquent | MemberWithDisputedCharge | DeepDelinquent and MemberWithDisputedCharge partly overlap. | Shown possible, DeepDelinquent and MemberWithDisputedCharge together: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, DeepDelinquent outside MemberWithDisputedCharge: a checked example of 1 record (Member)<br>Shown possible, MemberWithDisputedCharge outside DeepDelinquent: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, DeepDelinquent and MemberWithDisputedCharge together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-101, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Charge (a Charge of this): amount=0, reference="text 3", requestedOn=... |
| DeepDelinquent | LateEscalatedMember | DeepDelinquent and LateEscalatedMember partly overlap. | Shown possible, DeepDelinquent and LateEscalatedMember together: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, DeepDelinquent outside LateEscalatedMember: a checked example of 1 record (Member)<br>Shown possible, LateEscalatedMember outside DeepDelinquent: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, DeepDelinquent and LateEscalatedMember together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-101, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Escalation (an Escalation of a Ticket of this): raisedOn=1970-01-02,... |
| ChronicDelinquent | MemberWithDisputedCharge | ChronicDelinquent and MemberWithDisputedCharge partly overlap. | Shown possible, ChronicDelinquent and MemberWithDisputedCharge together: a checked example of 8 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, Ticket, Charge, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, ChronicDelinquent outside MemberWithDisputedCharge: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, MemberWithDisputedCharge outside ChronicDelinquent: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ChronicDelinquent and MemberWithDisputedCharge together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 DelinquencyFlag (a DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #2 DelinquencyFlag (a second DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #3 DelinquencyFlag (a third Delinquency... |
| ChronicDelinquent | LateEscalatedMember | ChronicDelinquent and LateEscalatedMember partly overlap. | Shown possible, ChronicDelinquent and LateEscalatedMember together: a checked example of 8 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, Ticket, Escalation, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, ChronicDelinquent outside LateEscalatedMember: a checked example of 6 records (Member, DelinquencyFlag, DelinquencyFlag, DelinquencyFlag, DelinquencyResolution, DelinquencyResolution)<br>Shown possible, LateEscalatedMember outside ChronicDelinquent: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, ChronicDelinquent and LateEscalatedMember together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 DelinquencyFlag (a DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #2 DelinquencyFlag (a second DelinquencyFlag of this): flaggedOn=2024-10-04, member=#0; #3 DelinquencyFlag (a third Delinquency... |
| MemberWithDisputedCharge | LateEscalatedMember | MemberWithDisputedCharge and LateEscalatedMember partly overlap. | Shown possible, MemberWithDisputedCharge and LateEscalatedMember together: a checked example of 5 records (Member, Ticket, Ticket, Charge, Escalation)<br>Shown possible, MemberWithDisputedCharge outside LateEscalatedMember: a checked example of 3 records (Member, Ticket, Charge)<br>Shown possible, LateEscalatedMember outside MemberWithDisputedCharge: a checked example of 3 records (Member, Ticket, Escalation)<br>Shown possible, outside both: a checked example of 1 record (Member)<br>Example, MemberWithDisputedCharge and LateEscalatedMember together: #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none; #1 Ticket (a Ticket of this): subject="text 3", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, member=#0, assignee=none; #2 Ticket (a second Ticket of this): subject="text 4", due=1970-01-01, prio... |

### Diagram

```mermaid
graph TD
  ActiveMember["ActiveMember"]
  Delinquent["Delinquent"]
  DeepDelinquent["DeepDelinquent"]
  ChronicDelinquent["ChronicDelinquent"]
  MemberWithDisputedCharge["MemberWithDisputedCharge"]
  LateEscalatedMember["LateEscalatedMember"]
  DeepDelinquent --> Delinquent
```

### Empty refinements

No record can be in these refinements, so the refinements are left out of the pairs.

- SelfReferral: this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral).

## Deposit

Deposit has 1 refinement. There are no pairs to compare.

### Hierarchy

- UnappliedDeposit

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  UnappliedDeposit["UnappliedDeposit"]
```

## Charge

Charge has 1 refinement. There are no pairs to compare.

### Hierarchy

- UnappliedCharge

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  UnappliedCharge["UnappliedCharge"]
```

## DelinquencyFlag

DelinquencyFlag has 1 refinement. There are no pairs to compare.

### Hierarchy

- OpenDelinquencyFlag

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  OpenDelinquencyFlag["OpenDelinquencyFlag"]
```

## Ticket

Ticket has 7 refinements. 1 pair splits the Ticket records between them, 1 pair never overlaps without covering every record, 3 refinements are always cases of another, 14 pairs partly overlap.

### Hierarchy

- ClosedTicket
- OpenTicket
  - OverdueTicket
- Unassigned
  - UrgentQueue
- NeedsAttention
  - OverdueTicket (listed again, a case of several refinements)
  - HighPriority
  - UrgentQueue (listed again, a case of several refinements)

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ClosedTicket | OpenTicket | ClosedTicket and OpenTicket split the records between them: every record is in exactly one of the two. | Proven impossible, ClosedTicket and OpenTicket together: this must be a ClosedTicket (from part 1), and must not be one (from part 2, through the definition of OpenTicket).<br>Shown possible, ClosedTicket outside OpenTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, OpenTicket outside ClosedTicket: a checked example of 1 record (Ticket)<br>Proven impossible, outside both: this must be a ClosedTicket (from part 2, through the negation of the definition of OpenTicket), and must not be one (from part 1).<br>Example, ClosedTicket outside OpenTicket: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| ClosedTicket | OverdueTicket | ClosedTicket and OverdueTicket never overlap. | Proven impossible, ClosedTicket and OverdueTicket together: this must be a ClosedTicket (from part 1), and must not be one (from part 2, through the definition of OpenTicket, through the definition of OverdueTicket).<br>Shown possible, ClosedTicket outside OverdueTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, OverdueTicket outside ClosedTicket: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, ClosedTicket outside OverdueTicket: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| ClosedTicket | HighPriority | ClosedTicket and HighPriority partly overlap. | Shown possible, ClosedTicket and HighPriority together: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, ClosedTicket outside HighPriority: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, HighPriority outside ClosedTicket: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, ClosedTicket and HighPriority together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| ClosedTicket | Unassigned | ClosedTicket and Unassigned partly overlap. | Shown possible, ClosedTicket and Unassigned together: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, ClosedTicket outside Unassigned: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, Unassigned outside ClosedTicket: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, ClosedTicket and Unassigned together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| ClosedTicket | NeedsAttention | ClosedTicket and NeedsAttention partly overlap. | Shown possible, ClosedTicket and NeedsAttention together: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, ClosedTicket outside NeedsAttention: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, NeedsAttention outside ClosedTicket: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, ClosedTicket and NeedsAttention together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| ClosedTicket | UrgentQueue | ClosedTicket and UrgentQueue partly overlap. | Shown possible, ClosedTicket and UrgentQueue together: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, ClosedTicket outside UrgentQueue: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, UrgentQueue outside ClosedTicket: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, ClosedTicket and UrgentQueue together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none; #1 TicketClosure (a TicketClosure of this): closedOn=2024-10-04T00:00, ticket=#0 |
| OpenTicket | OverdueTicket | OverdueTicket is always an OpenTicket, and strictly so: some OpenTicket is not an OverdueTicket. | Shown possible, OpenTicket and OverdueTicket together: a checked example of 1 record (Ticket)<br>Shown possible, OpenTicket outside OverdueTicket: a checked example of 1 record (Ticket)<br>Proven impossible, OverdueTicket outside OpenTicket: this must be an OpenTicket (from part 1, through the definition of OverdueTicket), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OpenTicket and OverdueTicket together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OpenTicket | HighPriority | OpenTicket and HighPriority partly overlap. | Shown possible, OpenTicket and HighPriority together: a checked example of 1 record (Ticket)<br>Shown possible, OpenTicket outside HighPriority: a checked example of 1 record (Ticket)<br>Shown possible, HighPriority outside OpenTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OpenTicket and HighPriority together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none |
| OpenTicket | Unassigned | OpenTicket and Unassigned partly overlap. | Shown possible, OpenTicket and Unassigned together: a checked example of 1 record (Ticket)<br>Shown possible, OpenTicket outside Unassigned: a checked example of 1 record (Ticket)<br>Shown possible, Unassigned outside OpenTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OpenTicket and Unassigned together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="low", openedOn=2024-10-04T00:00, assignee=none |
| OpenTicket | NeedsAttention | OpenTicket and NeedsAttention partly overlap. | Shown possible, OpenTicket and NeedsAttention together: a checked example of 1 record (Ticket)<br>Shown possible, OpenTicket outside NeedsAttention: a checked example of 1 record (Ticket)<br>Shown possible, NeedsAttention outside OpenTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OpenTicket and NeedsAttention together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OpenTicket | UrgentQueue | OpenTicket and UrgentQueue partly overlap. | Shown possible, OpenTicket and UrgentQueue together: a checked example of 1 record (Ticket)<br>Shown possible, OpenTicket outside UrgentQueue: a checked example of 1 record (Ticket)<br>Shown possible, UrgentQueue outside OpenTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OpenTicket and UrgentQueue together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueTicket | HighPriority | OverdueTicket and HighPriority partly overlap. | Shown possible, OverdueTicket and HighPriority together: a checked example of 1 record (Ticket)<br>Shown possible, OverdueTicket outside HighPriority: a checked example of 1 record (Ticket)<br>Shown possible, HighPriority outside OverdueTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OverdueTicket and HighPriority together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="high", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueTicket | Unassigned | OverdueTicket and Unassigned partly overlap. | Shown possible, OverdueTicket and Unassigned together: a checked example of 1 record (Ticket)<br>Shown possible, OverdueTicket outside Unassigned: a checked example of 1 record (Ticket)<br>Shown possible, Unassigned outside OverdueTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OverdueTicket and Unassigned together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueTicket | NeedsAttention | OverdueTicket is always a NeedsAttention, and strictly so: some NeedsAttention is not an OverdueTicket. | Shown possible, OverdueTicket and NeedsAttention together: a checked example of 1 record (Ticket)<br>Proven impossible, OverdueTicket outside NeedsAttention: this must be an OverdueTicket (from part 1), and must not be one (from part 2, through the negation of the definition of NeedsAttention).<br>Shown possible, NeedsAttention outside OverdueTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OverdueTicket and NeedsAttention together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueTicket | UrgentQueue | OverdueTicket and UrgentQueue partly overlap. | Shown possible, OverdueTicket and UrgentQueue together: a checked example of 1 record (Ticket)<br>Shown possible, OverdueTicket outside UrgentQueue: a checked example of 1 record (Ticket)<br>Shown possible, UrgentQueue outside OverdueTicket: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, OverdueTicket and UrgentQueue together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| HighPriority | Unassigned | HighPriority and Unassigned partly overlap. | Shown possible, HighPriority and Unassigned together: a checked example of 1 record (Ticket)<br>Shown possible, HighPriority outside Unassigned: a checked example of 1 record (Ticket)<br>Shown possible, Unassigned outside HighPriority: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, HighPriority and Unassigned together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none |
| HighPriority | NeedsAttention | HighPriority is always a NeedsAttention, and strictly so: some NeedsAttention is not a HighPriority. | Shown possible, HighPriority and NeedsAttention together: a checked example of 1 record (Ticket)<br>Proven impossible, HighPriority outside NeedsAttention: this must be a HighPriority (from part 1), and must not be one (from part 2, through the negation of the definition of NeedsAttention).<br>Shown possible, NeedsAttention outside HighPriority: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, HighPriority and NeedsAttention together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none |
| HighPriority | UrgentQueue | HighPriority and UrgentQueue partly overlap. | Shown possible, HighPriority and UrgentQueue together: a checked example of 1 record (Ticket)<br>Shown possible, HighPriority outside UrgentQueue: a checked example of 1 record (Ticket)<br>Shown possible, UrgentQueue outside HighPriority: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, HighPriority and UrgentQueue together: #0 Ticket (this): subject="text 1", due=2024-10-04, priority="high", openedOn=2024-10-04T00:00, assignee=none |
| Unassigned | NeedsAttention | Unassigned and NeedsAttention partly overlap. | Shown possible, Unassigned and NeedsAttention together: a checked example of 1 record (Ticket)<br>Shown possible, Unassigned outside NeedsAttention: a checked example of 2 records (Ticket, TicketClosure)<br>Shown possible, NeedsAttention outside Unassigned: a checked example of 1 record (Ticket)<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, Unassigned and NeedsAttention together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| Unassigned | UrgentQueue | UrgentQueue is always an Unassigned, and strictly so: some Unassigned is not an UrgentQueue. | Shown possible, Unassigned and UrgentQueue together: a checked example of 1 record (Ticket)<br>Shown possible, Unassigned outside UrgentQueue: a checked example of 2 records (Ticket, TicketClosure)<br>Proven impossible, UrgentQueue outside Unassigned: this must be an Unassigned (from part 1, through the definition of UrgentQueue), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (Ticket)<br>Example, Unassigned and UrgentQueue together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |
| NeedsAttention | UrgentQueue | UrgentQueue is always a NeedsAttention, and strictly so: some NeedsAttention is not an UrgentQueue. | Shown possible, NeedsAttention and UrgentQueue together: a checked example of 1 record (Ticket)<br>Shown possible, NeedsAttention outside UrgentQueue: a checked example of 1 record (Ticket)<br>Proven impossible, UrgentQueue outside NeedsAttention: this must be a NeedsAttention (from part 1, through the definition of UrgentQueue), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (Ticket, TicketClosure)<br>Example, NeedsAttention and UrgentQueue together: #0 Ticket (this): subject="text 1", due=1970-01-01, priority="low", openedOn=2024-10-04T00:00, assignee=none; today = 1970-01-02; now = 1970-01-02T12:00 |

### Diagram

```mermaid
graph TD
  ClosedTicket["ClosedTicket"]
  OpenTicket["OpenTicket"]
  OverdueTicket["OverdueTicket"]
  HighPriority["HighPriority"]
  Unassigned["Unassigned"]
  NeedsAttention["NeedsAttention"]
  UrgentQueue["UrgentQueue"]
  OverdueTicket --> OpenTicket
  OverdueTicket --> NeedsAttention
  HighPriority --> NeedsAttention
  UrgentQueue --> Unassigned
  UrgentQueue --> NeedsAttention
  ClosedTicket -. split .- OpenTicket
```

## AssignTicket

AssignTicket has 1 refinement. There are no pairs to compare.

### Hierarchy

- ApplicableAssignment

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  ApplicableAssignment["ApplicableAssignment"]
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 743 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `Member.lowestBalance <= 0` (id 1000000).
  - rule AdmitMember creates Member with the starting value 0, which never breaks the bound
  - rule TrackLowestBalance assigns this.lowestBalance = min(this.lowestBalance, this.balance), which keeps the bound when the old value meets the bound
- bound `Member.visitCount >= 0` (id 1000001).
  - rule AdmitMember creates Member with the starting value 0, which never breaks the bound
  - rule CountVisit assigns member.visitCount = member.visitCount + 1, which keeps the bound when the old value meets the bound
- bound `Member.engagementScore >= 0` (id 1000002).
  - rule AdmitMember creates Member with the starting value 0, which never breaks the bound
  - rule ScoreEngagement assigns this.engagementScore = count(visits), which keeps the bound when the old value meets the bound
- bound `Visit.minutes > 0` (id 1000003).
  - the act Visit: the prohibitions about Visit give minutes > 0
  - no rule writes Visit.minutes
- bound `Deposit.amount > 0` (id 1000004).
  - rule RecordDeposit creates Deposit with amount = amount, which never breaks the bound (using the prohibition 3: never (MakeDeposit where amount <= 0))
  - no rule writes Deposit.amount
- fact `never (Member where this is Delinquent and not (at least 1 of #1 DelinquencyFlag related to this by DelinquencyFlag.member where #1 is OpenDelinquencyFlag (which means: at most 0 of #2 DelinquencyResolution related to #1 by DelinquencyResolution.flag)))` (id 2000000). This fact holds at the end of a transaction and may be broken between commits.
  - Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration. The fact can be broken between commits, because the commit of the rule ApplyCharge: inputs refused at transaction end. The rule can leave a state that the constraint refuses.
- fact `never (Member where this is not Delinquent and at least 1 of #1 DelinquencyFlag related to this by DelinquencyFlag.member where #1 is OpenDelinquencyFlag (which means: at most 0 of #2 DelinquencyResolution related to #1 by DelinquencyResolution.flag))` (id 2000001). This fact holds at the end of a transaction and may be broken between commits.
  - Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration. The fact can be broken between commits, because the commit of the rule ApplyDeposit: inputs refused at transaction end. The rule can leave a state that the constraint refuses.

## Relationships that the rules make stronger

The facts change no relationship.
