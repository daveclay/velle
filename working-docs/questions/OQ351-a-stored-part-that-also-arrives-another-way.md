# OQ351 — May a stored part of an act also arrive another way?

**Status:** opened 2027-01-02 from the build of OQ94 D2. Needs Dave's decision: D1 awaits him.

**In plain terms:** a shop may add products one at a time, and may also receive a whole list of products at once. This question asks whether both ways can create the same kind of record.

**See:** Reference §6, "Parts that are stored when the act is not" · `checks.md` V22 (what may arrive with an act) · OQ94 (stored parts of an act that is not stored)

---

## 1. What runs today

A stored part has a field that points at the act the part arrived with. Velle fills the field in, and nobody else can, because the act is gone once the act has been handled. The compiler therefore reports an error when a stored part is also an act, or when a second act brings the same part. `compiler/src/test/kotlin/velle/shapes/StoredPartsOfAnActTest.kt`, "a stored part arrives only with the act its field points at", pins both errors.

A rule may create such a record today when the field is optional and the rule gives the field `none`. The same test file shows this in "a rule creates the same shape only when the field may be absent or the act is at hand".

## 2. What to decide

### D1. Whether an optional field lets the part arrive another way

Should a spec compile when a stored part is also an act, if the field that points at the first act is optional?

```
act ProductImport {                      -- never stored
    source: text
} with products

shape Product as act {                   -- stored, arrives alone or with an import. The compiler reports V22 (what may arrive with an act) here today
    productImport: one ProductImport?    -- filled in by Velle for an import, and absent when a product arrives alone
    sku: text
}

shape ImportLog {                        -- a stored record of each import
    source: text
}

rule LogImport when ProductImport {      -- runs for every import, so each import has an effect
    ImportLog from { source: source }
}
```

The recommendation is yes for an optional field, and to keep the compiler error for a required one. A hypothetical author would say: "Products are added one at a time, or in an import." The `?` says that a product may have no import.

**If we do it**
- Pro: one shape covers both ways of adding a product, and every rule and constraint over `Product` covers both.
- Con: the inputs that Velle generates must leave the field out, since a caller has no act to name. REST, GraphQL, and the generated Kotlin all change.

**If we don't**
- Pro: a stored part has one way in, which is simple to explain.
- Con: the author writes a second shape for an imported product and a rule that copies each one into `Product`. That copying is what OQ94 D2 set out to remove.

#### Proposed changes

- The compiler no longer reports V22 (what may arrive with an act) for a stored part that arrives another way when the field is optional. The message for a required field suggests the `?`.
- The generated inputs (`compiler/src/main/kotlin/velle/Codegen.kt`, `apis/json`, `apis/graphql`) leave the field out.
- Reference §6 says when a stored part may arrive another way.
