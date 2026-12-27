# UX flows

Sketches of the app's screens and how the user moves between them, to explain what each
control does in each context.

| Page | Artboard | File |
|---|---|---|
| 0 · Reference | 0.1 · Views and navigation | `Navigation.dc.html` |
| | 0.2 · Notifications | `Notifications.dc.html` |
| 1 · Flows | 1.1 · A normal school day | `Main.dc.html` |
| | 1.2 · The Alarm switch (bell) | `AlarmSwitch.dc.html` |
| | 1.3 · Automatic start off | `AutoStart.dc.html` |
| | 1.4 · The map | `MapView.dc.html` |
| | 1.5 · Per-run rules | `PerRun.dc.html` |
| | 1.6 · Heads-up zone | `HeadsUp.dc.html` |
| | 1.7 · School page | `School.dc.html` |
| | 1.8 · Bus cards, whose runs open the map | `Cards.dc.html` |
| 2 · Tests | 2.1 · This Street, That Street, The Other Street | `ThisStreet.dc.html` |

`canvas.json` lists the pages and artboards (names, positions, sizes). Each `.dc.html` is one
artboard in the Design canvas format. GitHub shows only their source: to see them, open the
[Design page](https://anderewrey.github.io/bus-tracker/design.html) of the site, which publishes
them from this folder. These files are the source; edits made in the canvas are copied back here.

How the sketches are drawn (what to show, notifications, labels, scenarios, naming):
[CONVENTIONS.md](CONVENTIONS.md).

An app change that alters a flow updates its artboard in the same pull request (DESIGN.md says
which artboard goes with which section).
