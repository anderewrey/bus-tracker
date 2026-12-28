# Writing tests

How to write a test and where it goes. What the tests cover is in [DESIGN.md](../DESIGN.md) §8.

All of them run on the computer, without a phone or an emulator:

```
./gradlew testDebugUnitTest
```

## Which kind of test

Take the first one that can answer the question:

1. **A decision** (does it ring, when does it start, what changed): a plain test of the function or
   class that decides, with no Android. If the decision sits inside a service or a screen, move it
   out first, when that makes the code simpler.
2. **A trip:** a scenario in `replay/`, in the class of its neighbourhood.
3. **What BusPlanner answers:** a test in `portal/`, with `FakePortal`.
4. **What the user sees, taps or hears:** a test in `phone/`, on the simulated phone.

Only the maps, the sound really heard and what the phone's maker adds are left to a real phone.

## Tests on the simulated phone

**Where they go**
- Notifications and screens are in separate classes. A screen whose tests grow gets its own class.
- One test, one thing the user does or sees. Its name says the rule, not the widget:
  `aHeadsUpZoneNeedsAMainZone`, not `drawNewButtonDisabled`.

**How they are written**
- **Prepare** by saving runs and settings like the app does, then show the app's own screen.
- **Act** like a user: find things by the text on the screen, then tap. No test tags or other code
  added to the app only for a test.
- **Check** what matters after the tap: what is saved, what is posted, or what the screen now
  says. Not colours, sizes or positions, nor every text on the page.
- Wait with `waitForIdle()`, never with a delay.
- Each test starts from an empty app and doesn't depend on another one.

**From page to page**
- A new page or link gets its line in `NavigationTest`, along with Artboard 0.1.
- A new notification gets its line there too, along with Artboard 0.2: post the real one, tap it, check the page.
- A test marked "Known gap" describes what the app does today, not what is wanted. Fixing the gap
  changes the test.

**A whole morning**
- For what only shows when everything works together, from the automatic start to the end. A single
  decision is tested on its own instead: it is faster and says better what broke.
- `SchoolMorning` is the phone: say what time it is, where the bus is and what the user taps, then
  check what is shown and what rings. The clock is the phone's own, so the hour never depends on
  when the tests run.

**What they don't do**
- No drawing on a map: it needs a real display. The page around it opens with an empty map; test what
  its buttons save.
- No request to a real server.
- No screenshots to compare: every small change of look would break them.

## For every test

- **A situation that happens in real life.** If it can't be told in one sentence, it isn't a test yet.
- **Made-up data only:** the bus, streets, school and zones the other tests use, never a real log's.
- **See it fail once:** break the app on purpose, check that the test catches it, then undo.
- **A bug found on the phone becomes a test** before it is fixed.
- Coverage shows what is forgotten. It is not a goal.
