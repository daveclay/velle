# 3. shape

A `shape` declares one kind of record your system keeps: its name and its typed properties.

```
shape Customer {
    name: text
    email: text
}
```

Each line names a property and its [type](Reference-05-Scalars). The records of a `shape` are always stored.

Four spellings say who creates a record and whether the record is stored:

| Spelling | Who creates one | Stored |
|---|---|---|
| `shape Receipt { ... }` | a [rule](Reference-11-rule-when-on), or somebody outside the system as part of an act ([§6](Reference-06-Relationships#inline-part-creation-with)) | yes |
| `shape Customer as act { ... }` | somebody outside the system | yes |
| `act CorrectEmail { ... }` | somebody outside the system | no ([§4](Reference-04-State-and-commits#acts-that-are-not-stored-act)) |
| `transient shape RequestedItem { ... }` | nobody alone; one arrives with an `act` | no ([§6](Reference-06-Relationships#an-act-that-is-not-stored-with-its-parts)) |

 A shape takes another shape's properties as its own by naming it after `is`, `shape SiteVisit is Dated { ... }` ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)).

Shape names start uppercase, property names lowercase ([checks.md, F1](checks#f1--name-resolution-and-casing)).

Related: [§6 relationships](Reference-06-Relationships), [§7 derived properties](Reference-07-Derived-properties), [§8 refinements](Reference-08-Refinements).
