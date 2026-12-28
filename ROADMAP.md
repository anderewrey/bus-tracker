# Bus Tracker roadmap

The order of the work. **What** each feature does and **how** is in [DESIGN.md](DESIGN.md); this file only says what comes next.

## Next, in order

1. **One card per bus** on the run list, with its pickup and its dropoff (§3.1)
2. **Turning the phone keeps the page open:** the pages become one list, the last one shown, instead of separate flags; Back always leads to the page the user came from (§8)
3. **More school days in the tests** (§8): the phone off when watching should start, no vehicle at the start, a moved stop and its two answers

## Waiting on a real event

- **Cancelled-bus notice:** format not seen yet; decide what it does then (§7.3, §9)
- **Alert ranges:** test the `RangeType` values the next time a notice is posted (§9)
- **Quiet mode override:** check on the phone that it rings through Do Not Disturb (§9)
- **Two buses:** follow two real buses at the same time, with a parent whose children take different ones (§7)
- **Delay notices:** compare BusPlanner's real wording with what the app reads (§7.3)
