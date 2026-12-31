# Bus tracker for Android: design

A native Android app (Kotlin) that replaces a BusPlanner portal's "Where's My Bus" page.
It runs entirely on the phone and needs no server.
It logs in to BusPlanner, polls the bus position around each planned stop time, shows the bus on a map,
and sends a dedicated notification when the bus enters zones drawn by the user.

UX flow sketches (screens joined by the user's actions) are in [`docs/ux/`](docs/ux/README.md): views and navigation in Artboard 0.1 (§3, §5.1–5.3), the notifications in 0.2 (§7), a normal school day in 1.1 (§4, §5, §7), the Alarm switch in 1.2 (§5), Automatic start off in 1.3 (§5), the map in 1.4 (§4), per-run rules (Automatic start, each run's Watching days, the bell) in 1.5 (§5), the heads-up zone in 1.6 (§6.1), the School page in 1.7 (§5.3), and the bus cards, whose runs open the map, in 1.8 (§3.1, §5.1). A change to one of these behaviours updates its artboard in the same pull request, following [`docs/ux/CONVENTIONS.md`](docs/ux/CONVENTIONS.md).

How the BusPlanner portal works is in [`docs/PROTOCOL.md`](docs/PROTOCOL.md). Versions, signing, GitHub Actions and releases are in [`docs/RELEASING.md`](docs/RELEASING.md).

---

## 1. Scope

**In scope**
- BusPlanner login, with automatic re-login when the server drops the session.
- Polling the bus position during watching periods.
- A map showing the bus, the stop and the zones. The automatic fit (and Fit view) keeps the bus, the stop and every zone of the run whole in view.
- A heads-up zone and a main zone per run, drawn on the phone.
- Dedicated, configurable notifications.
- Transportation alerts (late or cancelled bus) from the BusPlanner alerts API.

**Out of scope**
- School information and bell times.
- Route auto-recording. This may come later.
- GeoJSON import.
- Any server, cloud relay or third-party push service.
- Inferring speed, ETA or "stopped for X min".
- A "passed through between two fixes" alert.

**Account**
- The app takes one BusPlanner login: portal address, email and password.
  - **Portal address:** any BusPlanner portal, any domain (e.g. `example.mybusplanner.ca`, `busplanner.com`). Any `https://` address; a bare host gets `https://`; a path pasted from the browser is dropped (only the origin is kept); plain `http://` is refused, so the password never travels unencrypted.
  - Before logging in, the app checks that the address serves a BusPlanner login form ("No BusPlanner login page at this address" otherwise, "BusPlanner isn't answering (HTTP 503)" when it is down).
  - Kept on logout, with the email, for the next login. The BusPlanner page shows it with the email (§5.2.1).
- Every student on that account is available.
- **Several children on several buses:** every run of the account can be watched, also at the same time. Each has its own notification, alarm, delay and end; what happens to one leaves the others alone.
- The app has no other notion of users.

---

## 2. BusPlanner protocol

The portal is an ASP.NET WebForms site made for a browser, not an API. The app logs in with the portal's own form, reads the bus position by pressing the page's Refresh button through async postbacks, reads each student's stops from the ChildTransportInfo page, and reads late or cancelled bus notices from the alerts endpoint. It never trusts a session it hasn't seen working recently, and logs in again on any sign that the server dropped it.

The details (fields, postbacks, session hints, the alerts endpoint) are in [`docs/PROTOCOL.md`](docs/PROTOCOL.md), which keeps the numbers §2.1–2.4.

---

## 3. Account setup and data model

### 3.1 First login

After the first successful login, the app scans the BusPlanner account:
1. It lists the students from the dropdown.
2. For each student, it selects them and reads ChildTransportInfo (§2.3).
3. It groups the results into bus runs. Students who share a run share it in the app.
4. It shows the bus runs, one card per bus (Artboard 1.8). A bus makes only one run at a time, so its pickup and its dropoff share a card.

**A bus card** shows the bus, e.g. "B101", then each of its runs in a block of its own, as each opens its own pages:
- the title, e.g. "Pickup 7:33 AM ›", with today's BusPlanner notice in red at its end (§7.3);
- the stop address, always, because the pickup and the dropoff may be at different stops;
- the run's own Watching days, only when they aren't Monday to Friday (e.g. "Mon, Wed, Fri");
- while the run is watched, the status line (e.g. "1.1 km · This Street") and under it a small line "GPS 7:16:37 AM · checked 7:16:48 AM", then the watching status ("Watching until 8:03 AM", "Heads-up 7:24 AM · watching until 8:03 AM", "Rang 7:31 AM · watching until 8:03 AM");
- "No days set", when it has none;
- "No alarm: set a main zone ›" in red, while its Alarm switch is on but it has no main zone. It opens the run's page (§5.1);
- the Alarm switch (a bell) at the right (§5).

A tap on a run opens its map; the bell keeps its own tap. The watching period's times are not on the card: they are on the run's page (§5.1).

### 3.2 Rescans and schedule changes

The scan runs again in two cases:
- **By hand:** the user taps **Reload** on the BusPlanner page (§5.2.1).
- **Automatically:** once a day, when the first watching period of the day starts.

Each rescan compares the new results with the stored ones. These changes are detected:
- a new or removed run
- a bus replaced by another on the same half-day
- a moved stop (changed address or coordinates)
- a changed planned stop time
- a changed school

**When something changed:**
- Time changes are applied at once, so the watching period recentres on the new planned time.
- The daily rescan posts a Schedule change notification on the Bus alerts channel. It only says that changes were found; tapping it opens the **Changes screen**. A Reload that finds changes opens the screen directly.
- The run list shows a "Bus schedule changed" card with **See changes**.

**Changes screen**

This is a dedicated screen, not a pop-up, so the user sees exactly what the rescan found before deciding anything.
- It shows every changed stop as a whole, on one line for the past stop and one line for the new stop, without picking out which field changed. Each line holds the run, the stop type, the planned time and the address.
  For example:
  ```
  Past: B101 SMP_PU · AM Pickup · 7:33 · 12 This St
  New:  B101 SMP_PU · AM Pickup · 7:40 · 8 The Other St
  ```
- An added or removed run shows only its new or its past line.
- For each moved stop, or new run that replaces a previous one, the user chooses:
  - **Keep same configuration:** the zones and watching settings carry over.
  - **New configuration:** the run takes the zone that contains its new stop, if any, and the default settings.
- Changes that are already applied (planned times, school) need no choice: **OK** clears them.
- The screen stays reachable until every choice is made.

**Rules**
- A rescan saves the new runs at once. A moved stop or a replacing run keeps the past configuration until the user answers, so a rescan never changes the alarm by itself.
- A stop counts as moved when its address differs, or its position moved more than 30 m.
- A run whose key (bus + AM/PM) disappears is paired with a new run of the same half-day carrying one of its children: that is a replacing bus.
- A change still waiting when the next rescan changes the same run again becomes one change, from the oldest past to the latest new. One that went back to its past values disappears.
- The daily rescan runs apart from the watching, so turning the Alarm switch off right after the start doesn't cancel it. A failed rescan is only logged; the next period tries again.
- A watched run whose key disappears after a rescan stops watching, with the reason logged.
- The first scan of an account has nothing to compare with.

### 3.3 Data model

- **Account:** the portal address, the email, and the password encrypted with an Android Keystore key.
- **Student:** the GUID from the dropdown, nothing else. The app keeps no names, because what matters is the bus, and a parent knows which child takes which bus. The Log says "scan list 1: 4 stops".
- **Bus:** the bus number (e.g. `B101`), taken from the start of the run label.
- **Run:** one trip of a bus, identified by its bus and half-day (e.g. `B101 AM`), with its run label (e.g. `B101 SMP_PU`). A run holds:
  - its students
  - its stop (coordinates, address and scheduled time) and its school
  - its watching period and days
  - its heads-up zone and main zone (by id), the "Alarm only after the heads-up" option, and its end-of-watching rule (§5.1)
- **Zone:** a name typed by the user and a polygon of a few corner points. A zone can be used by several runs, or by one run only. What a zone does for a run comes from the run: whether the run uses it as its heads-up zone or its main zone.

The AM and PM runs of the same bus are separate runs, each with its own zones and rules, but they can share zones.

---

## 4. Runs and polling

- **One poll per run.** Students on the same run share one refresh.
- **The page is per child, not per run:** the AM and PM runs of a child read the same Where's My Bus page, so the same bus position and the same stop. A run's map and distance always use the run's own stop from the scan; the page's stop only when the run has none. A page stop more than 50 m from the run's own is logged once.
- **Run membership** (which run each student is on) is checked once per half-day (AM/PM).
  A student only changes bus when changing school.
- **Interval:** a fixed 30 s.
- **On an expired session:** log in again silently, then carry on (§2.2).
- **BusPlanner down** (HTTP 5xx, or no login form): the checks go on until the period's end. After 3 minutes without a check that works, for this or a missing network, a notification asks the user to watch for the bus (§7.1).
- **Login refused:** every watched run stops, with a notification (§7.1): more tries could lock the account.
- **Map refresh = countdown ring** (top right of the map). While the run is watched, a ring empties over the 30 s until the next automatic check, with the seconds left in the middle; it spins during a check. A tap checks now, through the watching loop, and the 30 s start again from that tap. A tap during a check is ignored. When the run is not watched: a plain ↻; a tap checks once. Left of it, the run's Alarm switch with a bell in its thumb and no label.
- **Bus position only while watched:** once a run's watching stops, its map shows no bus, its card shows no status line and its map says `Not watching` instead; the run's stop and zones stay. Opening the map of a run not watched shows no bus either, even with a position in memory. A tap on ↻ there shows the bus and the line until the map is closed; on the next opening they are gone again. The rule is decided when the screen is drawn (`shownStatus`): watched, or the answer to a ↻ made since this map was opened. Nothing is erased, so a check that ends just after watching stopped can't bring the bus back. The Log keeps every reading.

---

## 5. Watching periods

A watching period is the time span during which the app polls BusPlanner for one run.

- Each run has its own period, set on its page (§5.1).
- **Default:** centred on the planned stop time read from ChildTransportInfo, from 30 min before to 30 min after.
  For example, a 7:33 pickup is watched 7:03–8:03.
- Watching starts with an exact alarm, which starts the foreground service.
- **Days:** each run has its Watching days. The default is Monday to Friday.
  The app has no school-calendar information.
- Zone setup is the user's responsibility. With "Alarm only after the heads-up" on (§6.1), a period that starts after the bus has passed the heads-up zone never rings the alarm. The option is off by default.

**The Alarm switch.** The user decides one thing per run: "ring me for this run, yes or no". Watching is how the app does it, not a separate choice. One **Alarm** switch per run, beside the run on its bus card and in the map header, always about the run's current or next period:

| When | On | Off |
|---|---|---|
| Before the period | Starts by itself at the period start (on by default on the run's days) | Skips this period only; the next one is on again |
| During the period | Watching; rings when the bus enters the main zone | Stops watching |
| After it rang | Keeps watching (the map stays live) until an end rule below | Off then on again = ring again |

- No confirmation and no Undo bar: the switch shows its own state, and pressing it again undoes it.
- The switch has a bell in its thumb and no label, on the card and on the map. On the card it sits at the right of its run. The status under the run is in §3.1.
- **Silence** (on the ringing alarm only) stops the sound; the app keeps watching. It never changes the switch.
- **Stop watching** on the tracking notification turns the switch off.
- There is no "watch now for an hour" outside a period. The map's ↻ ring checks the bus at any time; a late bus is covered by the notice hints (§7.3).
- The choices are kept per period (skipped, turned on by hand, ended by itself); older than two days they are dropped. Opening the app during a period whose switch is on but which isn't watching (phone off at the start) starts it.
- While the global Automatic start switch is off (holidays), every run's Alarm switch is off; turning one on applies to that run's next period only.
- **Changes apply at once**, so nothing keeps an old state. Turning Automatic start off, or off until a day, stops a run that started by itself; turning it back on starts a period under way whose bell is on. Removing today from a run's days stops its watch; adding it starts a period under way. A period the user turned on or skipped by hand keeps that choice.

**Watching ends by itself when the first of these happens** (the switch then shows the next period):
1. The watching period ends, extended by a BusPlanner delay notice (§7.3).
2. The run's End of watching rule is met (§5.1). The defaults follow the stop type ("AM Pickup", "PM Dropoff" from ChildTransportInfo):
   - **Pickup run** (they get on at the home stop): **Bus parked at the school.** That means three readings in a row at the same spot (within 15 m, GPS jitter), inside the school's circle (100 m by default, §5.3), after the bus was seen away from the school during this period. The circle is 100 m rather than 50 m because a parked bus was measured 83 m from BusPlanner's school point. Leaving the main zone doesn't stop a pickup run.
   - **Dropoff run** (they get off at the home stop): **Bus leaves the main zone** after having entered it.
   - Only readings from checks that worked count. A failed check (network, error) keeps the previous reading for the screens, but that repeated position is not counted again, so failed checks never end watching or save a wrong parking spot. The same holds for the heads-up and main zones.

Nothing on a zone alert stops watching: **Silence**, opening it or swiping it away only stop the sound.

**The main-zone alarm rings once per watching period** (once a day per run, remembered across app restarts). Turning the Alarm switch off and on again lets it ring again: at the next check if the bus is still in the zone, otherwise when it next enters.

Once watching has ended, the run waits for its next watching period. Nothing restarts it by itself, not even entering a heads-up zone again.

**Automatic start**
- One exact alarm is set, for the next period start of any run on one of its days. It's set again after it fires, after each rescan, change answer or days change, on app open, after a reboot, after an app update, and after a clock or time-zone change.
- Permissions: `USE_EXACT_ALARM` (granted at install, no prompt), plus `SCHEDULE_EXACT_ALARM` up to API 32. An exact alarm is what lets Android start the watching service in the background. If exact alarms are revoked, the alarm is inexact, and a refused start posts "watching didn't start" on the Bus alerts channel.
- When the alarm fires, a run starts only if today is one of its days, it's inside its period, and it isn't already watched. Otherwise the skip is logged.
- Days are per run, part of its configuration. They carry over on rescans and reset to Monday to Friday on "New configuration". They are set in two places: the **Watching days** section of each run's page (§5.1), and the **Watching days** page for all runs, opened from the Automatic start card.
- **Global switch** (the Automatic start card, above the bus cards), for holidays. Turning it off asks:
  - **Off:** off until it's turned back on.
  - **Off until…:** opens a date picker (tomorrow at the earliest, opens on next Monday). The runs start by themselves again on that day, and the switch comes back on by itself.
  - **Cancel**

  Per-run days are kept untouched while the switch is off. A run's Alarm switch can still be turned on for its next period.
- The card's second line shows the days of all runs ("Mon–Fri", or "Custom per run" when they differ), after the off state when the switch is off. The whole card opens the **Watching days** page (its "All runs" view), because the card reads as one block; the switch keeps its own action. On that page a day some runs have shows as mixed, and tapping it gives that day to every run.
- Known gap: when the phone is off or rebooting at the period start, that period doesn't start by itself. Opening the app during the period starts it.
- Samsung: Battery must be "Unrestricted" for Bus Tracker, or One UI may put it to deep sleep and its alarms never fire.

### 5.1 Run configuration page

Everything about one run, on one page. **Run setup ›** on the run's map opens it, as do a run line on the overview (§5.3) and the red line on its bus card (§3.1); Back returns where it was opened from. A run on its bus card opens the map, not this page, because while waiting for the bus the map is what a parent wants. The card keeps what is needed quickly: the Alarm switch (§5). The global Automatic start switch stays on the run list.

**Title:** the bus and the planned stop, e.g. "B101 · Pickup 7:33 AM".

**Sections, in this order:**

1. **About this run** (read-only): bus, stop type and planned time, address, school ("known after the next rescan" when not known yet).
   - **School:** a route serves exactly one school. The run's school is the name of the same child's school stop of the same half-day on the same route (AM Dropoff for an AM run, PM Pickup for a PM run), saved with the run at each scan. "Bus parked at the school" uses only that school's position. A school that differs between two scans is a change ("school changed", already applied) on the Changes screen.
   - **Stop change waiting:** only while a stop change or replaced bus waits for an answer on the Changes screen, a red line "Stop changed: choose a configuration ›" opens it. Once answered, keep or new, nothing shows.
2. **Watching period:** the result ("7:03–8:03 AM"), then − and + buttons by 5 minutes for "before" and "after" the planned time, each 0 to 120, at least 10 minutes in all. A "Default: 30 min before and after" button shows when they differ. The period never crosses midnight. A change applies at once, also while the run is watched (its end moves, plus any BusPlanner delay), and the Alarm switch's choices about today's period follow it (a period switched off stays off). A run with no planned time can't be watched by itself.
3. **Watching days:** one checkbox per weekday (default Monday to Friday), then "Next automatic start: …", or "Automatic start is off … for all runs" while the global switch is off.
4. **Main zone:** the zone's name ("the alarm rings when the bus enters it") or "None: no alarm for this run", "Also used by …", and the buttons **Draw new**, **Edit**, **Choose** (a zone drawn for another run), **Remove** and **Test alarm**.
5. **Heads-up zone:** the zone's name ("a sound once when the bus enters it") or "None: no heads-up", "Also used by …" when other runs use it, and the buttons **Draw new**, **Edit**, **Choose** (a zone drawn for another run), **Remove** and **Test sound**. Under it, the **Alarm only after the heads-up** checkbox (§6.1). Without a main zone, **Draw new** and **Choose** are off and the page says "Set a main zone first."
6. **End of watching:** one choice, as radio buttons.
   - **Bus parked at the school** (default for a pickup run), as defined in §5.
   - **Bus leaves a zone** (default for a dropoff run).
   - **Bus enters a zone.**
   - **Only at the end of the period.**

   "Leaves" and "enters" are about the main zone unless another zone is picked under them ("Zone: …"). "Enters" only counts once the bus was seen outside the zone in this period, like the school rule, so a bus already inside at the start doesn't end it. A zone rule with no zone, or the school rule with the school's position unknown, ends nothing: only the period's end and the switch do (the page says so in small print). The Alarm switch and the period's end always apply, whatever is chosen. A change made while the run is watched counts from the next time watching starts.

The main zone comes first: it is the alarm. A heads-up only prepares for it, so it is added only once there is a main zone. One already there stays when the main zone is removed.

**Example (B101):**

| Run | Heads-up zone | Main zone | End of watching |
|---|---|---|---|
| AM Pickup 7:33 | That Street | Home zone | Bus parked at the school |
| PM Dropoff 2:39 | That Street | Home zone | Bus leaves Home zone |

**Shared zones:**
- Changing a zone used by other runs asks: **Change for all runs**, **This run only** (a copy for this run, with a new name), or Cancel.
- Removing a zone from a run doesn't delete it. A zone used by no run can be deleted on the overview (§5.3).

**Defaults when a run is first found:** its main zone is the zone that contains its stop, if any; no heads-up zone; the end of watching follows the stop type.

Period minutes, days, zones and the end of watching are part of the run's configuration: they carry over rescans and go back to the defaults on "New configuration" (§3.2).

**Not on the page:** the 30 s check interval (fixed) and per-child settings (the children on one run share the bus). Sounds and bus alerts are global, not per run: they live on the **Settings** page.

### 5.2 Settings page (global)

Opened from **Settings ›** in the run list's header. Settings is how the phone reacts; the overview is the user's setup.
- **Main zone alarm:** Sound (**Change** opens Android's sound picker; **Use default** resets it), Vibration, **Test alarm**, and **Android settings** for the channel (§7.1).
- **Heads-up zone:** the same rows for the heads-up zone's sound, which sounds once.
- **Bus alerts:** the "No vehicle" warning at watching start and BusPlanner's late or cancelled notices, each on or off (both on by default), then the notices' own Sound, Vibration, Test alarm and Android settings.
- **Quiet mode:** the Quiet mode override switch (§7.1).
- **Display:** "Distance to the stop", on by default. Off, the status line starts with the street ("This Street" instead of "1.1 km · This Street") on the cards, the map and the notification, from the next check, because the distance is of no use to some parents. Whatever the switch, the distance is gone once the bus has left the main zone in the period, because it is past the stop. Only a bus counted inside the zone can leave it, so one that crossed it before the heads-up keeps its distance.
- **Troubleshooting:** a "Debug ›" row: the Log, Test alarm and Check for update (§8, Updates).
- **Test build** (test builds only): **Import from Bus Tracker** (§8, Configuration import).
- These settings are kept apart from the login: logging out keeps them.

### 5.2.1 BusPlanner page

Opened from **BusPlanner ›** in the run list's header, beside **Settings ›**. Everything that comes from BusPlanner; Settings keeps how the phone reacts.
- **Account:** the portal and email, and **Log out**, which forgets the password only. Logging in again with the same email brings back the runs with their settings, and a period under way goes on; another email starts with new runs.
- **Reload from BusPlanner:** **Reload**, with the last one: "Last: today 7:03 AM (daily) · no change" (or "by hand", "2 change(s)"). Changes found open the Changes screen. It also fetches today's notices.
- **Schedule changes:** "N waiting · See changes ›", or "None waiting." The card on the run list stays.
- Today's notices are not here: they show beside each run on the bus cards (§7.3).

### 5.3 Overview page: schools, runs, zones

Some things belong to the account, not to one run: a school's position is used by every run going there, and a zone can be used by several runs. One page, "Schools, runs and zones", lists everything the app knows, and each line opens its own page to see or change it. It is opened from **Schools & zones ›** in the run list's header.

| List | Each line shows | Opens |
|---|---|---|
| **Schools** | name, where its position comes from, the circle's size, runs going there | the School page (below) |
| **Runs** | bus, stop, time, address | the run page (§5.1) |
| **Zones** | name, runs using it ("Used by no run" with a **Delete** button, after a confirmation) | the zone screen (§6.2) |

At the top, in red: stop changes waiting ("Stop changed: choose a configuration ›", to the Changes screen) and schools to choose among several ("<school>: choose the right school ›", to the School page).

**Zones from the overview:** a zone line opens the zone screen on that zone; Save changes it for every run using it (there is no "this run only" here: that stays on the run's page). **Draw new zone** opens the zone screen on the first run's stop; the new zone becomes the main zone of every run without one whose stop is inside it (the page says which), else it waits to be chosen on a run's page.

**School page** (Artboard 1.7)
- A map with the school's pin (green, draggable; a tap on the map moves it there, which also places a school with no position), its "at school" circle, BusPlanner's own point (white dot) and where the bus parked (blue dots). A slider sets the circle from 25 m to 300 m by 5 m. Nothing changes until **Save**. A pin left on BusPlanner's point saves only the circle.
- **Each dot has its button,** so no legend is needed: each button starts with the mark of the dot it is about, and says how far it is from the pin.
  - **Blue dots, AM and PM:** a morning run learns where the bus parks on arrival (AM), an afternoon run where it waits before leaving (PM). Each is labelled on the map and replaced by the next of its half-day (the time is kept too). The two can be some 30 m apart.
  - **Blue button: "Suggest a circle · 35 m".** A suggestion for the circle, not the pin on one spot: centred between the AM and PM spots, half their distance plus 20 m, rounded up to 5 m (`fitSpots`); with one spot only, a circle on it (25 m, the smallest). It moves the pin and sets the circle; Save keeps it. On it, "Suggested circle · here". Before anything is learned, "Circle suggestion: after the next runs".
  - **White button: "Back to BusPlanner's point · 117 m":** moves the pin there with the 100 m circle; like the blue one, nothing is kept until Save. Saving BusPlanner's point with the 100 m circle removes the correction. On the point with the 100 m circle, it says "BusPlanner's point · here"; on the point with another circle, "Back to BusPlanner's point". Without a BusPlanner point, "BusPlanner's point: unknown".
- **The Position line** says where the pin on screen comes from: "BusPlanner's point", "bus parking" (on a blue dot), "suggested" (the suggested circle) or "placed by hand", plus " · not saved" while the pin or the circle differs from what is saved. With no pin: "Position unknown: "Bus parked at the school" is off for the runs going there."
- **Several possible schools:** when the school's name matches several of BusPlanner's schools, the page says "BusPlanner has several schools that could be this one. Choose the right one:" with one button per candidate. A choice fetches its position at once and is remembered for the next rescans.
- **Learning where the bus parks is apart from the end rule.** During every watched run going to the school, whatever its end rule, the same detection runs within the school's circle **or 100 m, whichever is larger**, once per period, and never ends watching: 3 readings in a row within 15 m, without the "seen away first" condition of the end rule, so a bus already waiting at the school when an afternoon run starts is learned too. So the blue dot shows up even when the circle is too small or a little off, and the page shows it outside the circle. Each new spot replaces the last, with its time. A BusPlanner point more than 100 m from where the buses park still needs a first correction by hand. The learned spots only feed this page.
- **Corrections belong to the school,** so every run going there uses them. They are kept apart from the login (logging out keeps them), by the school's name. A rescan never changes them; when BusPlanner's own point of a corrected school moves more than 30 m, the Log says so and the corrected position is kept.

**Finding the school on BusPlanner:** the name on the child's school stop is looked up in the SchoolInfo list (§2.3), ignoring case, accents and extra spaces. A school chosen before comes first, then one exact name, then the only name containing it (or contained in it). Several: no guess; the school's position stays unknown, the overview shows it in red, and its School page lists the candidates. No match: the school shows as "position unknown", and the user can place it on the School page. A lookup that fails (network) keeps the position from the last scan.
- Until the school's position is known, "Bus parked at the school" is off for the runs going there: only the period's end and the Alarm switch end them, so a wrong school never ends watching early.
- The bus status line names the school within its circle or 150 m, whichever is larger.

**Possible later:** the school area could be a drawn zone (e.g. the exact bus loop) instead of the circle around a point.

---

## 6. Zones

### 6.1 Logic (per run, per watching period)

Artboard 1.6 · Heads-up zone.

- A run has at most one **heads-up zone** and one **main zone** (`Run.headsUpZone`, `Run.mainZone`). Both are optional, but the run's page adds a heads-up zone only once there is a main zone (§5.1).
- Each zone fires at most once per run per watching period. Turning the Alarm switch off and on lets both fire again.
- "Inside" uses ray-casting point-in-polygon on lat/lon.
- Each fix is tested independently. Because fixes are 200–450 m apart, a zone should be at least about 500 m long along the route.

**The heads-up zone**
- Drawn, edited, chosen or removed on the run's page like the main zone, in its own section under it. Drawing it shows the main zone faintly. It can serve several runs through Choose; a new heads-up zone is never given to other runs by itself (only a new main zone is).
- **It sounds once:** when a check sees the bus inside it after a check outside (or at the first check), a notification "B101 entered That Street zone", with no text under it (being in the zone is the news), on its own channel (Heads-up zone: its sound and vibration in Settings, Test sound on the run's page), without the insistent flag. It sits beside the run's own notification; opening it opens the app on the run. It goes away when the main zone's alarm rings, which takes over, or when watching ends for any reason. The card says "Heads-up 7:24 AM · watching" until the alarm rings. Logged as "bus entered heads-up zone …, sounding once".

**The main zone** rings the alarm when a check sees the bus inside it (§7.2).

**"Alarm only after the heads-up"** (a checkbox under the heads-up zone, off by default):
- Off: the main zone rings whether or not the heads-up sounded. This is the default because a strict chain is fragile with fixes 200–450 m apart.
- On: a check inside the main zone before the heads-up sounded doesn't count (logged once: "bus in main zone … before the heads-up zone, no alarm"), so the first check inside after it rings. This helps when the bus crosses the main zone on another part of its route before coming back through the heads-up zone. The price, said on the page: if no position falls in the heads-up zone, the alarm doesn't ring.
- With no heads-up zone, the option does nothing.

**Map:** the heads-up zone is drawn lighter with a dashed outline; the main zone in full.

Both zones carry over rescans, and go back to the defaults (option off) on "New configuration".

### 6.2 Drawing

1. The map moves as usual the whole time (drag, pinch, double-tap; mouse drag and wheel on the emulator).
2. Each tap on the map places the next corner; corners are joined by straight lines, in the order they were tapped. **Undo** removes the last one. A tap and a drag are different gestures, so no mode switch is needed.
3. **Done** (3 corners or more) is the user's confirmation that the outline is complete: only then is the shape closed (last corner back to the first) and filled.
4. The corners are dots that the user can drag to adjust the shape, before and after Done.
5. The user types the zone's name. Its role comes from the section of the run page it is drawn from (Heads-up zone or Main zone); a zone drawn from the overview is a main zone.

**Zone screen:** a full-screen map on the run's stop, drawn by taps as above. While drawing: **Undo**, **Done**. Once closed (and for an existing zone): **Redraw** (clears the corners, back to taps). A name field, **Save** (closed shape only), **Cancel**. Zone names are unique, ignoring case: a name another zone has shows "Another zone has this name" and Save waits; "This run only" on a shared zone needs a new name too, as it makes a second zone.

**Shared zones:** saving a changed zone that other runs use asks **Change for all runs** or **This run only** (a copy for this run), or Cancel. A new main zone also becomes the main zone of every other run without one whose stop is inside it (the AM and PM runs of one stop): the run page says so.

**Storage:** zones are kept on the phone apart from the login (logging out keeps them); a run points to its zones by id. A rescan keeps each run's zones, also when its stop moved, until "New configuration" on the Changes screen, which gives the zone containing the new stop, if any. A run seen for the first time gets the zone containing its stop, if any. The zone's corners are written to the Log when saved.

---

## 7. Notifications

### 7.1 Notification types

These are Android NotificationChannels, created on the first app launch. Android runs no app code at install.

| Type | Purpose | Default behaviour |
|---|---|---|
| Heads-up zone | The bus entered the run's heads-up zone. | Sounds once (§6.1) |
| Main zone | The bus entered the main zone. | Rings until acknowledged |
| BusPlanner notice | A late or cancelled bus, from the alerts API (§2.4). Title `B102: Delayed 15 minutes from original time`, the comment in full, then `RouteRun · posted 7:36 AM`. | Sounds once |
| Bus alert | A rescan found changes (§3.2), BusPlanner has no vehicle at watching start, or watching didn't start. | Sounds once |
| BusPlanner not answering | No check has worked for 3 minutes while an alarm is expected, or BusPlanner refused the login. | Stays until **Got it** or opened; an outage sounds again every minute until then, a refused login goes away once watching works again |
| Watching | A live status line. | Silent and ongoing |

**Only the main zone rings,** so an insistent sound always means the bus is there. Everything else sounds once at a time. The main zone's alarm works like a ringtone or a clock alarm:
- The sound (and vibration, if on) loops until the user opens the notification, taps Silence, or swipes it away.
- This uses Android's insistent flag.

**Settings in the app**, per type with a sound (main zone, heads-up zone, BusPlanner notice):
- **Sound:** Android's own sound picker (notification sounds, ringtones and alarm sounds). The default follows the phone's default notification sound. **Use default** (shown only when another sound is set) goes back to it. Known limits of the system picker: Samsung's picker doesn't scroll to the current sound, and Back keeps the selection (no Cancel).
- **Vibration:** on or off.
- **Versioned channels:** Android fixes a channel's sound once it exists, so each change makes a new channel (`main_zone_v1`, `main_zone_v2`, …) and deletes the old one. The version is kept apart from the login, so it survives a logout. The new channel starts from the old one's sound, vibration and importance, so changes made in Android's settings are kept.
- **Quiet mode override** (one switch for all of them, off by default): the channels' sound plays as an alarm (`USAGE_ALARM`) and the notification is marked as an alarm (`CATEGORY_ALARM`). Do Not Disturb lets alarms through by default, so no special access is needed; the sound plays at the alarm volume, like a clock alarm. The channel's bypass flag is set too.

### 7.2 Content

There is no decoration: no coloured icon, no map snapshot, nothing beyond what the user needs.

- **Title:** `B101 entered <zone name as typed by the user>`.
- **Text:** `1.1 km · <street>`. The parts are:
  - the distance from the stop (can be turned off, §5.2)
  - the street name from the phone's built-in Geocoder (see **Street name** below)
- **GPS time** (the raw fix time from the server, with no "X s ago"): under the status line, not with the street, on the bus card and the map; not in the notifications. It shares one small line with the last check, and on the map with the watching status too: "GPS 7:16:37 AM · checked 7:16:48 AM · Watching until 8:03 AM". Each piece keeps its spaces unbroken, so a narrow screen wraps only between pieces, and a piece that starts a line has no "·" before it, so none ends a line either. A status made of several pieces ("Rang 7:30 AM · watching until 8:03 AM") is split into them, so a line is never cut inside "AM". In the map header only the title and the status line sit beside the Alarm switch and the ↻ ring; this small line and "Run setup ›" run under them, over the whole width.
- **Street name:** the street is a hint for the user, not a fact, so when the geocoder is ambiguous the app shows several names rather than judging finer and finer cases.
  - The app asks for 10 candidates (`getFromLocation(lat, lon, 10)`, `GEOCODER_CANDIDATES`) and measures how far each one's own position (a building, not the street) is from the bus. Among those with a street, the nearest sets d, and every street within d + 25 m (`STREET_MARGIN_M`) is shown, nearest first, each name once, joined by " / " (`This Street / That Street`). With no candidate that has a street and a position: the first candidate's address line before its first comma (a stop's name, e.g. `This St After That St`). Never a whole address line. Nothing is specific to one city.
  - Why: near a bus stop, Google's geocoder answers with the stop first, with no street; its order is not the distance order; and the streets that don't belong are among the farthest. Ranks 6 and 7 often hold an address nearer the bus than the first 5, so 10 candidates name the bus's street more often than 5.
  - **A status field that never blocks:** the checks, the zones, the end rules and the alarm never wait for the geocoder. A new bus position starts a lookup in the background and gives up the run's previous one; an answer for a position the bus has left is dropped; 10 s at most. Meanwhile the line says `finding street…` (`920 m · finding street…`), then the street(s) as soon as the answer comes: on the screens at once, and on the tracking notification in silence, except while its alarm rings (an update would stop the sound; the next check brings it). No answer, more than 10 s, or no geocoder on the phone: `street unknown`. At the school, the school's name, with no lookup.
  - Each `poll` line in the Log ends its bus position with the place the screen shows then, `(This Street)`, `(finding street…)` or the school's name. The Log also has one line per lookup with how long it took: `street at 44.70000,-63.30000: This Street (182 ms)`, `unknown (95 ms)` when the geocoder answered without a street or failed, `expired` past 10 s (a lookup given up for a newer position isn't logged).
  - Android 13+ asks through a listener; Android 10 to 12's blocking call runs on a background thread, never the main one.
- **Buttons:** Open map and **Silence** (stops the sound only).
- **Opening one** shows its page, whatever page the app was left on; Back then leads to the run list. A test alarm leaves the page as it is.
  - **The bus** (tracking, heads-up zone, main zone, BusPlanner notice, BusPlanner can't be read): the run's map.
  - **Bus schedule changed:** Changes.
  - **Login refused:** the BusPlanner page, for its Log out.
  - **No vehicle, watching didn't start:** the run list. No vehicle is usual on a day off, and opening the app is enough to start watching.
- **Tracking notification:** shows the same text line plus the run label, with Open map and **Stop watching** (turns the run's Alarm switch off, §5).
  - It updates silently on each fix.
  - Android 14+ lets the user clear it (swipe, Clear all). It comes back at once and watching goes on, so clearing the other notifications never turns the alarm off. Only Stop watching and the Alarm switch stop watching.
- **One notification per run,** because a tracking notification and an alarm side by side is one too many. When the bus enters the main zone, the run's tracking notification *becomes* the alarm (same notification, main zone channel, ringing): title `B101 entered <zone>`, Open map and Silence.
  - Silence, opening it or clearing it answers it: the sound stops and the notification goes back to the tracking line, which carries on. Turning the Alarm switch off removes it.
  - **It rings for 1 minute at most, then goes back to the tracking line by itself.** A parent busy with the children stops it quickest with a volume key, which Android takes as "mute this sound"; the app can't see that, nor the shade pulled down. For that minute the checks don't update it (an update would stop the sound); then the live line comes back and any sound left stops. It also goes back to the tracking line as soon as a check sees the bus out of the main zone, so a bus only passing through the zone rings it for about 30 s only. A volume key, Silence, opening it or clearing it stops it sooner.
  - **With two runs watched,** starting or ending one leaves the other's alarm ringing. Android gives the service one notification of its own and removes it when the service takes another, so the service keeps the first run's until that run is over and its alarm answered.
  - When watching ends: an alarm that rang less than a minute ago stays until answered (e.g. the period's end, with the bus still in the zone); an older one goes away in silence.
  - BusPlanner notices and the "No vehicle" warning stay separate notifications.
- **No vehicle:** the status line (card, map, tracking notification) just says "No vehicle", because the full text there is too long. BusPlanner's full message pops up once at the top of the map area, just under the header, only as the answer to a tap on ↻. It goes away by itself after 8 s, as a snackbar (not a toast: Android 12+ cuts toasts to two lines). The one-time "No vehicle" warning notification keeps the full text. Without a bulletin and without a position: "No bus position".

### 7.3 Notice hints

**All day on the bus card:** today's BusPlanner notice for a run shows in red at the end of its title, watched or not, from the time it is seen until the end of the day. The notices are fetched while watching (each round), when the app comes to the front, and after a reload; a failure keeps what is shown.

The app acts on what BusPlanner notices say, not only shows them. The newest notice for the run's bus (§2.4) is the one that counts.

- **Delay extends the period.** `Action` "Delayed N minutes from original time" (any case, "Minutes" or "minutes") → the run's period end moves to the planned end + N minutes. A newer notice replaces the older one, so 15 then 30 gives +30, not +45. For example, a 7:03–8:03 period with a 30-minute delay runs to 8:33.
  - Applies to a run being watched when the notice is seen, if the notice was posted in the same half-day as the run (AM before noon, PM after), so a morning notice still listed at 14:00 doesn't stretch the afternoon run. Such a notice doesn't sound or show on the afternoon run either; it's logged.
  - The start isn't moved: watching earlier costs nothing.
  - The status under the run shows the new end, e.g. "Watching until 8:33 AM" (the red title already says "delayed 30 minutes"). The Log records the change.
  - An `Action` the app can't read (no number, hours, other wording) changes nothing; it still sounds as a notice and is logged in full.
- **Shown on the run.** While a delay notice for the bus is listed, the run's title on its bus card gets " · delayed 30 minutes" appended in red, e.g. "Pickup 7:33 AM · **delayed 30 minutes**". The map header's title does the same. A notice the app can't read appends its `Action` text in red instead. No extra line.
- **Cancelled bus:** not seen yet. When the format is known, decide whether it should turn watching off for that period.

---

## 8. Android implementation

**Platform**
- **Language:** Kotlin, with Jetpack Compose for the screens.
- **Target:** Android phones, Android 10 (API 29) or newer.
- **Android versions** (checked 2026-11-09):
  - **compileSdk and targetSdk: 37** (Android 17), the latest. Google Play has required 36 for new apps and updates since 2026-08-31; the app is installed from its APK, so Play's rule doesn't bind it, but keeping the latest target keeps it ready.
  - **minSdk: 29** (Android 10). The floor comes from what the app needs, not from reach: the tracking service starts with a foreground service *type* (`dataSync`), which exists from API 29 on; going lower means a second code path for phones from 2019 and before. Google's distribution of 2026-10-01 has Android 16 first (25.4 %) and Android 11 still at 10.5 %, so Android 10 and newer is the large majority of phones in use.
  - Raising it to 33 would only drop the blocking Geocoder branch, which runs off the main thread anyway (§7.2, Street name), so it stays at 29.
  - **Raise minSdk only for a feature that needs it**, and write the reason here. Lowering it isn't planned: a phone that old is a poor choice for an alarm that must ring.
  - **Build:** Java 17 bytecode (the minimum of Android Gradle Plugin 9); any JDK 17 or newer builds it. The tests need JDK 21, for the Android they simulate.
- **Official and test builds:** the official app ("Bus Tracker") and test builds ("Bus Tracker dev", "Bus Tracker PR <number>") have different app IDs, so they install side by side, each with its own data (sign-in, zones, runs). If two have the same run turned on, both ring. Versions, app IDs, signing and GitHub Actions are in [`docs/RELEASING.md`](docs/RELEASING.md).
- **Configuration import:** a test build starts empty, so it offers **Import from Bus Tracker**, on the login screen (one tap) and in the Test build section of Settings (after a confirmation). The official app never shows it.
  - It copies the official app's sign-in, runs, zones, schools (corrections, where the bus parked), the Alarm switch's choices and the settings, including the sounds and vibration of the alerts. This build's own are replaced; its watching stops first, and its automatic starts follow the copy.
  - A one-way copy, not shared data: the official app only answers, so a test build can't change it. The official app logs "configuration exported to <app id>", the test build "configuration imported".
  - **How:** the official app has a `ContentProvider` (`content://io.github.anderewrey.bustracker.export`, method `export`) that answers only apps holding the permission `io.github.anderewrey.bustracker.permission.EXPORT_CONFIG`, whose protection level is *signature*: Android grants it only to apps signed with the app's key. Every build declares and holds it under that one name. The answer is JSON: each preference file with its values' types, the password decrypted (each app encrypts it with its own Keystore key, so it travels apart and is encrypted again on arrival), and the ringing channels' sound and vibration (the channel versions stay each app's own).
  - When the official app is missing, the import says "Bus Tracker isn't installed, or its version can't export yet: update it first." A build signed with another key can't be installed next to the official app at all, as both declare the permission (see [`docs/RELEASING.md`](docs/RELEASING.md), Signing).
- **Updates:** there is no Play Store, so nothing else tells a parent a new version is out. The official app (never a test build) asks GitHub by itself once a day, when it comes to the screen, for the latest full release. **Check for update** (Debug screen) asks right away, in any build; the answer is a line of the log. The request carries nothing about the user. When a newer version exists, the run list shows "Bus Tracker 0.23 is out · Download ›", which opens the same APK link as the site's Download button; Android's installer does the rest. The card goes away once the new version is installed. How "newer" is decided is in [`docs/RELEASING.md`](docs/RELEASING.md), Updates.
- **In the logs:** the Debug screen shows the build under its title (name, versionName, build time in UTC). Each app start writes an "app start" line with the build, the app ID, the versionCode, the build type (release or debug) and the Android version, so a log file says which build wrote it; Copy starts with the same line, and Export adds it as `bustracker-build.txt` in the zip.
- **UI language:** English only; the text is in the code.
- **Times on screen: 12-hour style,** like BusPlanner's ("2:51:12 PM"), in `data/Clock.kt`: "Pickup 7:33 AM", "7:03–8:03 AM" (AM or PM once when the range doesn't cross noon, "11:30 AM–12:30 PM" when it does), "checked 2:51:12 PM", "Watching until 8:33 AM", "Next automatic start: Mon Nov 16, 7:03 AM". The Log keeps 24-hour times.

**Tests** (on the JVM, without a phone or an emulator, `app/src/test`; how to write one: [docs/TESTING.md](docs/TESTING.md))
- **The decisions are apart from Android:** `monitor/Watcher.kt` decides what each check means for a watched run, `runNotice` which BusPlanner notice counts and whether it sounds, and `CheckHealth` what a failed check changes for the next one. `MonitorService` and `Session` apply them.
- **Trip replays** (`replay/`): a test gives a run, its zones and a trip (one made-up position every 30 s) to the app's own `Watcher`, and compares what it decides, with the times. One test class per neighbourhood, with its trips and the zones to combine with them, drawn on the Tests page of `docs/ux`.
- **Automatic starts** (`SchoolWeekTest`): a whole week, each start setting the next one, with holidays or a period switched off.
- **The portal** (`portal/`): the app's own client talks to `FakePortal`, a made-up BusPlanner on the computer running the tests, for the login, the bus position, a lost session, and a rescan up to the saved runs.
- **Notices** (`NoticesOfTheDayTest`) and **failed checks** (`CheckHealthTest`): one reading or check after the other, and what the app does at each.
- **A simulated phone** (`phone/`, with Robolectric), on the oldest Android the app accepts and on a recent one: the notifications as Android gets them (ringing or sounding once, Silence, a tap, a swipe) and the app's own screens, tapped like a user would.
- **From page to page** (`NavigationTest`): the whole app on the simulated phone, with empty maps: what each link and notification opens, and where Back leads.
- **The first day** (`FirstDayTest`): a new parent logs in to `FakePortal`, a wrong password included, finds the runs of one or two children, and gets the first alarm.
- **Whole mornings** (`SchoolMorningTest`), on the simulated phone with `FakePortal`: the app starts watching by itself, follows the bus, rings and stops, also when nobody answers, the session is lost, the bus is late, BusPlanner has no vehicle, the phone was off or the user stops watching.
- **A moved stop** (`MovedStopTest`): where the alarm rings before the parent answers, and after each answer.
- **Two buses** (`TwoBusesTest`): two children on two buses, watched at the same time; what happens to one run leaves the other alone.
- **In CI:** the run's page shows what the app decided on each trip.
- **Coverage:** `./gradlew createDebugUnitTestCoverageReport` (JaCoCo) shows what no test reaches. CI shows it per file (`scripts/coverage.py`). It is there to find gaps: no minimum to reach.
- **Made-up data only:** never positions, streets or schools from a real log.
- **Not covered:** the maps, which need a real display, and what only a real phone does: the sound heard, Do Not Disturb, battery saving.

**Background work**
- **Watching:** a foreground service runs only during watching periods, with service type `dataSync`. `location` isn't used, because the app reads the bus position from the server, not the phone's GPS.
- **Scheduling:** `AlarmManager.setExactAndAllowWhileIdle` with the `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` permission. Alarms are re-registered after a reboot (`BOOT_COMPLETED`).

**Permissions**
- `POST_NOTIFICATIONS` (Android 13+).
- `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, and the exact-alarm permissions (§5).

**Network and storage**
- **HTTP:** OkHttp with a cookie jar and no automatic redirects; jsoup parses the hidden fields and labels.
- **Storage:** SharedPreferences for the login, runs, zones, schools and settings. The password is encrypted with AES-GCM under an Android Keystore key.

**Map**
- **Library:** MapLibre Native for Android. osmdroid was archived in November 2024.
- **Tiles:** a keyless OpenStreetMap-based source ([OpenFreeMap](https://openfreemap.org)), with no Google account or API key.
- **Layers:**
  - the bus marker
  - the stop marker
  - the zone polygons (heads-up and main styled differently)
  - the drawing-mode overlay
- **Street names:** `android.location.Geocoder`, which is free and needs no key; 10 candidates per lookup, the nearest streets shown as in §7.2. A phone (or emulator image) without Google services has no geocoder: no street in the status line.

**Words and labels on screen:**

- **One word, "watching":** `Not watching`, `Watching until 8:08 AM`, "Watching period", "End of watching", "watching didn't start", the notification channel "Watching". The code names that mirror these labels follow (`WatchingDaysScreen`, `ACTION_STOP_WATCHING`, `WATCHING_CHANNEL`, whose channel id stays `tracking` since Android keeps channels by id); the Log, `MonitorService` and the rest of the internals say "monitoring".
- **Stop watching** on the tracking notification; **Test alarm** for the alarm's test buttons (Debug, Settings, run page); **Reload from BusPlanner** for the rescan (one-way: "sync" would say both ways), on the BusPlanner page (§5.2.1); **Watching days** for the days views, so only the global switch is called "Automatic start".
- **"›" on every card or row that opens something:** the runs on the bus cards (they open the map), the Automatic start card, the rows of the overview and Settings' Debug row. **The run list's header:** the title "Bus runs", then "BusPlanner › · Schools & zones › · Settings ›" on the line under it, so the three fit on a phone.
- **Upright only on a phone:** no page is laid out for a phone on its side. Android ignores this on a large screen, so on a tablet the app turns, with the same pages stretched.
- **A run's own Watching days on its card** when they aren't the usual Mon–Fri ("Mon, Wed, Fri"); none shown for Mon–Fri, and "No days set" when there are none. The three levels: Automatic start for every run (holidays), each run's Watching days for its own needs (afternoons only, a parent who takes some days), the bell for a one-off exception (Artboard 1.5).
- **Back** leaves a view and leads to the one it was opened from; the zone editor keeps **Cancel**, as it drops a drawing. The open views are one list, the last one shown. Opening a notification leads to its view, whatever was open; one about a run also answers the run's alarm. When Android starts the screen again by itself (automatic dark theme, text size, app closed in the background), the app shows the run list, as it doesn't remember its last use, and a ringing alarm goes on.
- **The map's header shows the watching status** ("Watching until 8:08 AM", "Rang 7:31 AM · watching"), like the card.
- **Red means "needs attention"** (alarm, notices, old data, schedule changes, errors), kept as one colour on purpose.
- **Debug is in Settings** (Troubleshooting, at the end); the login screen has its own Debug link.
- A zone edited from the run page asks "this run only" or "all runs"; from the overview it changes all runs.

---

## 9. Open items

- **A cancelled bus notice.** Only "Delayed" notices have been seen; a cancellation should look the same, with another `Action`.
- **Alert ranges, next time a notice is posted.** The Today/Future filter is done by the server (Future reloads the page, which sets `hfRangeType`; the table then sends it as `RangeType`). Notices are removed once over and there is no history, so the ranges could not be compared yet. Next time, call `GetBusNotifications` with `RangeType` `""`, `"0"`, `"1"`, `"2"`, `"-1"`, `"All"`, null and none, and see whether any returns Today and Future together.
- **Quiet mode override:** check on a phone that it rings through Do Not Disturb.
