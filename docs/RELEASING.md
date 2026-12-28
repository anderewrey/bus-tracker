# Releasing Bus Tracker

How versions, app IDs, signing, GitHub Actions and releases work, for whoever maintains the app.
What the user sees of it (official and test builds side by side, the "new version" card) is in
[DESIGN.md](../DESIGN.md) §8.

## Versions

Nothing about the version is maintained by hand: it only says which code is installed.
Everything comes from git in `app/build.gradle.kts`.

- **versionCode:** the build time, in minutes since 1970-01-01 UTC. To read one:
  `date -u -d @$((versionCode * 60)) '+%F %R'`. Android installs an update only when this number
  goes up (or stays equal), so each new build installs over the last one, whatever its branch or
  commit; rebuilding an older commit installs too. Only an APK built earlier than the installed
  one is a downgrade, which Android refuses (`adb install -r -d` forces it for debug builds). The
  same commit built twice gets two numbers; the versionName says which code it is.
- **versionName:** `git describe --tags --long --always --dirty --match "[0-9]*"`: the last
  version tag (the `build-N` tags of the GitHub releases don't count), the commits since it, the
  commit, and `-dirty` for uncommitted changes. `0.22-1-g5a71da1` is one commit after tag `0.22`;
  on the tag itself it's just `0.22`. Without any tag in reach (a copy with no tags), it falls
  back to the commit alone.
- Version tags are put by **Run workflow** when a tested build is promoted (below). Between them
  nothing changes by hand.

## Official and test builds

Each kind of build has its own app ID, so a test build never replaces the official app or its
data, and there is never a downgrade to go back:

| Build | App ID | Name on the phone |
|---|---|---|
| Release build of `main`, no uncommitted changes | `io.github.anderewrey.bustracker` | Bus Tracker |
| Pull request N (GitHub Actions) | `….bustracker.prN` | Bus Tracker PR <number> |
| Anything else (any debug build, other branch, uncommitted changes, detached HEAD) | `….bustracker.dev` | Bus Tracker dev |

Each app has its own data (sign-in, zones, runs); if two have the same run turned on, both ring.
A test build can copy the official app's setup with **Import from Bus Tracker** (DESIGN.md §8,
Configuration import). A bad official build is undone by a `git revert` on `main`: a newer
commit, so it installs as an update.

**Build types:** the official app is a **release** build, test apps are **debug** builds (or a
release build of anything but a clean `main`).
- **Release:** optimized and shrunk by R8 (about 16 MB instead of 46 MB on the phone), not
  debuggable. Names are kept (`-dontobfuscate` in `app/proguard-rules.pro`), so logs and crash
  traces stay readable. The app has no reflection of its own; the libraries bring their own R8
  rules.
- **Debug:** not optimized; debuggable, so a computer with USB debugging can read the app's files
  (`adb shell run-as`) and force a downgrade.

## Signing

An update installs only if it is signed with the same key as the installed app, and changing the
official app's key means uninstalling it (its data is lost). So there is **one key for
everything**, release and debug, local and GitHub. The configuration import also needs the same
key on both apps.

- The key is a PKCS12 file outside the repo, made once with `keytool`, with one password for the
  file and the key (alias `bus-tracker`). Losing it means no more updates for the installed app:
  keep a backup.
- Local builds read it from `~/.gradle/gradle.properties` (`busTrackerKeystore`,
  `busTrackerKeystorePassword`, optional `busTrackerKeyAlias`). GitHub reads it from the secrets
  `SIGNING_KEYSTORE` (the file in base64) and `SIGNING_PASSWORD`.
- Without the key, builds are signed with Android's debug key: a clone builds and installs as is.
  Such a build can't be installed next to the official app, as both declare the import
  permission.

## GitHub Actions

`.github/workflows/ci.yml`:

- **Every pull request and push to `main`:** license headers and unit tests. The run's page shows
  what the app decided on the made-up trips, and what the tests cover (DESIGN.md §8, Tests).
- **Pull request:** also a debug build. The APKs (`bus-tracker.apk` for phones,
  `bus-tracker-emulator.apk`) are kept 30 days on the run's page, under Artifacts, each on its own
  and not zipped (`upload-artifact` with `archive: false`): a tap downloads the .apk itself.
  Downloading still needs a GitHub login.
- **Push to `main`:** also the release build, published as a GitHub **pre-release** once the
  tests, which run beside it, have passed: tag `build-<versionCode>`, title the versionName, notes
  the commit's message, the two APKs attached. Without the key's secrets, the run fails instead
  of publishing an APK with a throwaway key. The run's page keeps the APKs too, and for one day a
  zipped `apks` artifact (APKs, version, notes) for the prerelease job.

`.github/workflows/release.yml`, only with its **Run workflow** button: makes an official version,
then publishes the site as of that version (below).

`.github/workflows/site.yml`: publishes the site, called by `release.yml` or with its own **Run
workflow** button (below).

## Run workflow: making an official version

There is no pre-release to make by hand before a version; only **Run workflow** to launch. Every
merge into `main` is an intermediate build, published as a pre-release. When one has been used
long enough and is good, Run workflow makes it the official version: the same commit, built again
so the app is named after the version (`0.23`, not `0.23-0-g6fe0ddd`). The code is the one
tested; the new versionCode makes the phone take it as an update. Next builds are named after it
(`0.23-1-g…`).

- Where: Actions tab › Release › Run workflow, also in GitHub's phone app.
- Two fields, both optional: the build (`build-N`; empty: the latest pre-release) and the version
  (`0.23`; empty: the minor version after the last version tag, from `scripts/next-version.sh`).
- It builds that commit again with the version tag on it, then pushes the annotated tag, replaces
  the release's APKs, renames it to the version, replaces its notes with the changelog's
  text (below), and makes it a full release, the latest one. About 3 minutes.
- Then it publishes `site/`, with the sketches of `docs/ux`, on GitHub Pages from the version's
  commit (Settings › Pages › Source: GitHub Actions, once). The site shows the version
  parents can download, so a change to it waits for the next version. If only this part
  or the changelog's fails, "Re-run failed jobs" on the run does it again.
- To publish the site alone: Actions tab › Site › Run workflow. Its field is the version (empty: the
  latest one), or `main` for a correction that can't wait and is true of the latest version.
- It refuses a build that isn't a pre-release, a version tag that already exists, a build
  with nothing new in the changelog, or one made before the last version got its section there. When
  it refuses or the build fails, nothing is pushed or changed.
- The fields' labels are fixed text in `release.yml` (GitHub can't compute them), so each
  pre-release's notes start with what Run workflow would make of it ("To make this build version
  0.23: Actions > Release > Run workflow, with empty fields while it is the latest pre-release, or
  with build build-N."). The run's summary page shows what it did (pre-release, name in the app,
  versionCode, release).
- The release keeps its `build-N` tag, which no longer matches the new APK's versionCode.
- The workflow pushes the tag itself, so no tag push is needed from a computer.

## Release notes

[CHANGELOG.md](../CHANGELOG.md) holds one section per version, the newest first. A version's
section is the text of its GitHub release, so it says what changed in the app,
not how it was done.

- The commit that makes a visible change also adds its line under `## Since last release`,
  always the first section. Use the headings **New**, **Improved** and **Fixed**, only those
  needed.
- Run workflow takes that text from the commit it promotes (`scripts/release-notes.sh`), then moves
  it, in a commit on `main`, to a section named after the version (`scripts/changelog-version.py`).
  Lines added or reworded since that commit stay under `## Since last release`: delete the reworded
  ones by hand.
- To correct the text, make a new build, or edit both the GitHub release and the version's section.
- One paragraph or list item is one line in the file: GitHub keeps line breaks in release notes.
- The build and its versionCode go under the text, in small print.

## Updates

The official app (its own app ID, release build) asks GitHub by itself once a day, when it comes to
the screen, for the latest full release
(`api.github.com/repos/anderewrey/bus-tracker/releases/latest`; pre-releases are never "latest").
Test builds ask only from the Debug page (DESIGN.md §8, Updates). The request carries nothing about
the user (User-Agent `BusTracker`).

- A release is newer when its tag number (`build-N`, the versionCode of the pre-release it was
  promoted from) is above the installed versionCode. The installed official version, built again
  after its pre-release, is never older than its own release, and any release made after the
  installed build is newer.
- The run list then shows "Bus Tracker 0.23 is out · Download ›", which opens the latest
  release's `bus-tracker.apk`, the same link as the site's Download button.
- Logged as "update check: 0.23 is out (build-N)", "update check: up to date" or "update check:
  error …".
