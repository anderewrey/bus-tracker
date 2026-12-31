# Changelog

What changed in each version. Each section is the text of that version's [release](https://github.com/anderewrey/bus-tracker/releases).

## Since last release

## 0.26

### Improved

- When BusPlanner can't be read for 3 minutes, a notification tells you to watch for the bus yourself. It sounds every minute until you answer it.
- A notification tells you when BusPlanner refuses your login, such as after a password change. Once you log in again, watching goes on.

### Fixed

- When BusPlanner is down as watching starts, then comes back, the alarm still rings.
- Logging out, such as to enter a new password, no longer loses your runs' settings. Only logging in with another email does.

## 0.25

### Improved

- Opening any notification about a run stops its alarm.
- The run list says when a run has no main zone, so no alarm, and leads to where you set it.

### Fixed

- An alarm no longer stops by itself when Android restarts the app's screen, such as when the dark theme turns on or off.

## 0.24

### Improved

- One card per bus, with its pickup and its dropoff, so two buses fit on the screen.
- A run's page shows the main zone first, then the heads-up zone. You can add a heads-up zone once the run has a main zone.
- What ends watching: a change made while a run is watched counts from the next time watching starts.
- Back always leads to the page you came from.
- On a phone, the app stays upright when you turn it.
- BusPlanner's late and cancelled notices sound once. Only the main zone's alarm keeps ringing.
- Settings › Debug can check for an update right away.

### Fixed

- With two buses watched at the same time, one's alarm no longer stops when the other starts or ends.
- Opening a notification shows its page (the bus on the map, the changes or the run list) even when the app was left on another page, such as Settings.

## 0.23

**Bus Tracker watches your child's school bus and rings when it gets close.** This is the first public version.

### What it does

- Starts watching by itself on school days, around the bus's time
- Shows where the bus is, on a map and in a notification
- Rings when the bus enters the zone you drew, even in Do Not Disturb if you allow it
- Can give you a heads-up earlier, from a second zone
- Tells you about delays, cancellations and schedule changes posted on BusPlanner

### What you need

- Android 10 or newer, and a parent account on your school board's BusPlanner portal
- Tested with one portal only so far: yours may work differently

### Install

Download `bus-tracker.apk` below, then follow the [guide](https://anderewrey.github.io/bus-tracker/guide.html). `bus-tracker-emulator.apk` is for developers.

Not affiliated with BusPlanner.
