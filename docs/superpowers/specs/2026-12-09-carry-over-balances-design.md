# Carry-over balances and "change who pays" — design

Date: 2026-12-09 · Status: approved, built on `feature/carry-over-balances` · Size: medium feature (short design)

## Why

Money owed on one trip often gets paid back on the next one. Today every trip is its own
world, so an old debt either stays open in an old trip forever or gets settled outside the
app. The manager wants to:

1. **Carry a debt into another trip**, so it is settled together with that trip's spending.
2. **Add a debt by hand** ("X owes me ₹300") that didn't come from any trip.
3. **Change who pays**: Devang owed me ₹500 but gave it to K, so now K owes me ₹500.
   Same amount, only the person who owes it changes. One action, no extra steps to record.

The user is always the trip manager, so everything here is manager-only, like recording
payments today.

## Goals, non-goals, anti-goals

- Goals: the three actions above, each one tap-through; balances, Settle up, Insights and
  the widget stay right on every phone.
- Non-goals: a request/approve flow for members; the app suggesting carry-overs on its own
  when a trip is created (can come later); carrying kitty balances.
- Anti-goals (a failure even if it works): a carried ₹500 showing up as trip spending
  (totals, budget, category charts, stats); the same debt counted in two trips at once.

## Approaches considered

1. **Save every move as a payment record with a tag. (Picked.)** Payments already stay out
   of spending totals, budget and charts (`SpendTotals` only reads expenses), and the
   balance maths already handles any payment between any two people. Needs a small database
   update. Firestore rules don't change (settlements are manager-write with no field checks).
   Friends on the older app version still get correct balances, with a plainer label.
2. Save the carried amount as an expense line. Every spending total, budget, chart, stat,
   export and the widget would need a filter to skip it; one missed filter inflates spending.
3. A new kind of record. Cleanest, but new table, sync code and a Firestore rules deploy, and
   friends on the older version wouldn't see it at all, so their balances would differ.

## How each action is stored

All three are ordinary `Settlement` rows (from → to, amount) with a new `kind` tag. The
existing maths (`from` balance goes up, `to` balance goes down) does the rest.

| Action | Trip | Record | Effect |
|---|---|---|---|
| Change who pays: Devang's ₹500 → K | same trip | `HANDOVER` from Devang to K | Devang is clear, K owes the ₹500 |
| Carry Devang's ₹500 out of Goa | Goa (old) | `MOVED_OUT` from Devang to me | Goa debt closes |
| … into Manali, K pays | Manali (new) | `CARRIED_IN` from me to K | K owes me ₹500 in Manali |
| By hand: K owes me ₹300 | any trip | `CARRIED_IN` from me to K, note "Old loan" | K owes me ₹300 |

Who pays in the new trip can be the same person or someone else, so carrying over and
changing who pays work together in one step. The person who gets paid doesn't have to be
the manager: any open line in the old trip can be carried.

### New fields on `Settlement`

- `kind`: `PAYMENT` (default, today's payments), `HANDOVER`, `MOVED_OUT`, `CARRIED_IN`.
- `linkId`: the same id on the `MOVED_OUT` and `CARRIED_IN` halves of one carry-over.
- `linkedTripName`: the other trip's name, saved as text. Friends in the new trip may not
  have the old trip on their phone, so the label can't look it up.

Room schema 6 → 7: three `ALTER TABLE settlements ADD COLUMN` lines (`kind TEXT NOT NULL
DEFAULT 'PAYMENT'`, `linkId TEXT`, `linkedTripName TEXT`). The Firestore mappers read and
write the three fields; a missing `kind` reads as `PAYMENT`.

## Screens

**Settle up (manager), on each open line except kitty lines: "Change who pays".**
Pick another member (not the payer, not the person being paid, not the kitty). Amount
starts at the full line and can be lowered, not raised. Saves one `HANDOVER`.

**Settle up (manager): "Bring in old balance" button.**
1. Choose where from: your other trips on this phone that you manage and that still have
   open lines, or "Add by hand".
2. From a trip: pick one of its open lines ("Devang pays you ₹500").
3. Confirm: amount (full by default, can be lowered), **who pays here** and **who gets
   paid here**, both picked from this trip's members. They start filled in when the same
   person is found: you are always you; others match by the same claimed device, else the
   same name (the matching Insights already uses). Nobody found → the picker starts empty
   and Save says "Pick who pays in this trip". Payer and payee can't be the same person.
4. Save writes `MOVED_OUT` in the old trip and `CARRIED_IN` in this trip together.

By hand: who pays, who gets paid, amount, optional note. Saves one `CARRIED_IN`.

```
Manali · Settle up
  K pays you ₹800
  ─ Payment history ─
  K owes you ₹500 · from Goa
Goa · Settle up
  ─ Payment history ─
  Devang's ₹500 moved to Manali
  Devang's ₹200 moved to K
```

### Labels

One label function (`Settlement.describeMove`) used by Settle up history, member detail and
the trip summary text (`TripSummaryBuilder`), so they all agree. The amount sits next to it:

- `HANDOVER`: "K pays instead of Devang".
- `MOVED_OUT`: "Devang's payment to you moved to Manali".
- `CARRIED_IN`: "K owes you · from Goa" (or the note, or "added by hand").
- `PAYMENT`: unchanged.

(Built: the member page uses the same sentence rather than its own "Moved to K" phrasing.)

The trip page says where your balance came from, under "Your balance" (`carryOverNote`):
"₹167 brought in from Test" in the new trip, "₹167 moved to New" in the old one, and
"Includes ₹167 brought in from Test" when expenses also count. "Who owes whom" shows even
before the first expense, so a carried balance always has its line.

Activity entries reuse `SETTLEMENT_RECORDED` / `SETTLEMENT_UNDONE` with the new sentences,
so older app versions don't meet an unknown activity type.

## Undo and delete

Removing either half of a carry-over also removes the other half when it is on this phone,
so the debt goes back to the old trip. The confirm text says so ("This also reopens
Devang's ₹500 in Goa"). The undo snackbar after saving undoes both halves. A `HANDOVER`
is removed like a normal payment.

## Rules that stay the same

- Ended and locked trips still accept these records, as they accept payments today.
- Insights needs no change: the old trip's line is closed and the new trip holds the debt,
  so the debt is counted once.
- Friends on app version 2.0 see `CARRIED_IN` as "You paid K ₹500" and so on. Their
  balances are still right.

## Checks

- Unit tests: each `kind` gives the expected balances and Settle up lines; a carry-over
  counts once in the Insights maths; removing one half removes both.
- Migration 6 → 7 on a copy of a v6 database keeps every existing payment as `PAYMENT`.
- On the emulator: carry a line between two trips, change who pays, add one by hand, undo
  each, and check the trip totals don't move.

## Left to the builder

Exact sheet layout and wording (within the Liquid Glass components already in use), and
where the "Bring in old balance" button sits on Settle up.
