# Bus Tracker

An unofficial Android app for **BusPlanner** parent portals ("Where's My Bus"). It watches your
child's school bus during the times you choose and rings an alarm when the bus enters a zone you
drew on the map, so you know when to head out to the stop.

> **Not affiliated with BusPlanner or its makers.** The app reads the same web pages your browser
> shows after you sign in to your portal. It was built and tested with **one portal only**; other
> portals may lay out their pages differently. Use it as a convenience, never as the only way you
> keep a child safe.

## What it does

- **Signs in to your portal** (any `https://` BusPlanner portal address, your email and password)
  and finds every student on the account and their bus runs (pickup and dropoff).
- **Watches each run during its own period**, started automatically on the days you pick, with a
  per-run Alarm switch. Checks the bus position every 30 s, like the portal's Refresh button.
- **Several children, several buses:** runs can be watched at the same time, each with its own
  notification, alarm and end.
- **Main zone, drawn on the phone:** tap the corners of an area around your stop. When the bus
  enters it, an alarm rings (through Do Not Disturb if you allow it).
- **Map** with the bus, your stop and the zone, a countdown to the next check, and how old the
  position is (old data shows in red).
- **BusPlanner notices** (delays, cancellations) for your bus sound once, and a delay extends the
  watching period.
- **Rescans** the account daily and shows what changed (time, stop, bus).
- Handles the portal's dropped sessions by itself: see [docs/PROTOCOL.md](docs/PROTOCOL.md) §2.2.

## Privacy

- Your password stays on the phone, encrypted with a key from the Android Keystore. It is only
  ever sent to the portal address you typed, over https (plain http is refused).
- The app talks to: your portal, the map tiles server ([OpenFreeMap](https://openfreemap.org)),
  and Android's own Geocoder for street names. Nothing else; no analytics.
- The official app asks GitHub once a day whether a new version is out, and sends nothing about
  you.
- Logs stay on the phone; the Debug screen can export them for debugging. They contain your
  stops, schools and the bus positions, so share them with care.

## Building

Requirements: JDK 21 or newer (17 is enough without the tests), the Android SDK (compile SDK 37),
and a device or emulator with Android 10 (API 29) or newer.

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

The APKs are in `app/build/outputs/apk/debug/` and `app/build/outputs/apk/release/`, one per CPU
type: `arm64-v8a` for most phones, `x86_64` for the emulator.

The version comes from git; there is nothing to edit. Only a release build of a clean `main` is
the app "Bus Tracker"; any other build installs beside it as "Bus Tracker dev" (or "Bus Tracker
PR <number>" for a pull request on GitHub), with its own data. Such a test build can copy the
official app's setup in one tap ("Import from Bus Tracker"), when both are signed with the same
key. See [docs/RELEASING.md](docs/RELEASING.md) and DESIGN.md §8, Configuration import.

Builds are signed with your own key when `~/.gradle/gradle.properties` names it, otherwise with
Android's debug key (see [docs/RELEASING.md](docs/RELEASING.md), Signing):

```properties
busTrackerKeystore=~/.android/bus-tracker.jks
busTrackerKeystorePassword=...
```

Every source file starts with an SPDX license header. A pre-commit hook refuses a commit without
it; turn it on once in your clone:

```bash
git config core.hooksPath .githooks
```

GitHub Actions runs the same header check, the unit tests and the debug build on every push.
Its **Trip replay** workflow replays made-up bus trips and expected behaviors are validated.
Each push to `main` also publishes a pre-release under
[Releases](https://github.com/anderewrey/bus-tracker/releases), and **Run workflow** promotes a
tested one to an official version: see [docs/RELEASING.md](docs/RELEASING.md).

## Documentation

- [DESIGN.md](DESIGN.md): how the portal works, what the app does and why.
- [docs/PROTOCOL.md](docs/PROTOCOL.md): the BusPlanner portal's pages and requests, as the app
  uses them.
- [docs/RELEASING.md](docs/RELEASING.md): versions, signing, GitHub Actions and releases.
- [docs/TESTING.md](docs/TESTING.md): how to write a test and where it goes.
- [docs/ux/](docs/ux/README.md): sketches of the screens and flows.
- [CHANGELOG.md](CHANGELOG.md): what changed in each version.
- [ROADMAP.md](ROADMAP.md): what comes next.

The examples in the code and docs use real street names (This Street, That Street and The Other
Street, Porters Lake, Nova Scotia) with made-up stops, buses, schools and zones.

## License

[GPL-3.0-or-later](LICENSE): GPL version 3, or any later version. Apps built from this code must stay open source under the same license. Each source file says so in its first two lines (SPDX).
