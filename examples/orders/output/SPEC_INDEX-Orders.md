# Spec Index — Orders

Generated from the Velle spec (testgen.md). One file per business state;
each case below is an executable test.

## OrderSpec.kt

- TakePayment - a new Order produces a Charge

## OrderLineSpec.kt

- ReserveStock - a new OrderLine produces a Reservation

## ReviseNotesSpec.kt

- RecordRevision - a new ReviseNotes produces a NoteRevision
- DropNotes - a new ReviseNotes 

## RewrittenNoteSpec.kt

- RewriteNote - a new RewrittenNote sets customization.note

## PriceRequestSpec.kt

- QuoteRequest - a new PriceRequest produces a Quote and a QuoteLine

## CatalogueUpdateSpec.kt

- RecordCatalogue - a new CatalogueUpdate produces a CatalogueLine

## PriceChangeSpec.kt

- RecordPriceChange - a new PriceChange produces a PriceRecord

## StockDeliverySpec.kt

- BookStockIn - a new StockDelivery produces a GoodsInEntry

## StockLotSpec.kt

- NoteLotSource - a new StockLot produces a LotSource

## Not yet generated

- never #1: complex comparison subject
- never #2: shape is not an act
- never #3: multi-conjunct predicate
- never #4: complex comparison subject
- never #5: complex comparison subject
- never #6: complex comparison subject
