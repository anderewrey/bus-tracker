# BusPlanner portal protocol

How Bus Tracker talks to a BusPlanner parent portal. The portal is a web site made for a browser,
not an API: the app sends the same requests a browser sends after a parent signs in, and reads
the same pages. This file is section 2 of [DESIGN.md](../DESIGN.md), so the numbers §2.1–2.4
are the same in both.

## 2. BusPlanner protocol

Base URL: the portal address given at login (DESIGN.md §1); every path below is on it.
The site is ASP.NET WebForms, so every POST must send back the page's hidden fields:
`__VIEWSTATE`, `__VIEWSTATEGENERATOR`, `__EVENTVALIDATION` and the `hf*` fields.

**User-Agent:** send a normal browser User-Agent.

**Cookies:** keep a cookie jar and store every `Set-Cookie`, including those on 3xx and 4xx responses.

**Redirects:** never follow them automatically. A 3xx response to `/Login` means the session has expired.

### 2.1 Login

1. Send `GET /Login?ReturnUrl=%2fSubscriptions%2fWheresMyBus&LoginType=Subscriber` and collect the hidden inputs.
2. POST the same URL with the hidden inputs plus these fields:

| Field | Value |
|---|---|
| `ctl00$MainContent$glogin$lLogin$UserName` | email |
| `ctl00$MainContent$glogin$lLogin$Password` | password |
| `__EVENTTARGET` | `ctl00$MainContent$glogin$lLogin$btnLogin` |

3. **Success** is a 302 response that does not point to `/Login`, together with the `.ASPXAUTH` and `SubscriberAUTH` cookies.
   An HTTP 5xx, or a page without the login form, means the portal is down: try again at the next check.
   Anything else is a login failure. Show it to the user, and don't retry in a loop.

The login form has no CAPTCHA. The reCAPTCHA exists only on account creation, which the app never touches.

### 2.2 Bus position (Where's My Bus)

**Page:** `GET /Subscriptions/WheresMyBus?showParentPopup=True`. This page carries:
- the hidden fields
- the student dropdown `ctl00$ctl00$MainContent$ddlStudents`, whose options are student GUID → name

If the page has no student list, the session has expired.

**Select a student:** send a full postback with:
- `__EVENTTARGET=ctl00$ctl00$MainContent$ddlStudents`
- the dropdown set to the student's GUID

Only send it when the student differs from the one currently selected.

**Use the Refresh button, not the timer.** The page has a timer, `Timer1`, created with `"enabled":false`, so the portal never refreshes by itself. A Timer1 postback only repeats the data the page was loaded with: in one observed series, 37 of 39 checks came back identical, and the other two brought no new bus position. The portal's **Refresh** button (`ctl00$ctl00$MainContent$NestContent$MapRefresh`, a submit button inside `UpdatePanel_Map`) makes the server fetch a new position. In a signed-in browser, every Refresh returned a newer "Updated Time", about 30 s behind the clock, while timer postbacks in between stayed unchanged.

**Refresh:** each check is one async postback to the same URL, about 23 KB.

Form fields:

| Field | Value |
|---|---|
| `ctl00$ctl00$scriptManager` | `ctl00$ctl00$MainContent$NestContent$UpdatePanel_Map\|ctl00$ctl00$MainContent$NestContent$MapRefresh` |
| `__EVENTTARGET` | empty |
| `ctl00$ctl00$MainContent$NestContent$MapRefresh` | `Refresh` |
| `__ASYNCPOST` | `true` |
| `ctl00$ctl00$MainContent$ddlStudents` | selected GUID |
| other fields | the whole form, as the browser posts it, with hidden fields updated from the last response |

Headers:
- `X-MicrosoftAjax: Delta=true`
- `X-Requested-With: XMLHttpRequest`

The page (GET, about 64 KB) is loaded only at the first check, after a login, after a rescan, after a failed or empty check, and after a second network failure in a row (a single one only retries the Refresh). The page calls no separate data service: the bus position only comes in `hfBusLocation`, inside these responses.

**Response:** the MS Ajax delta format, a repeated sequence of `length|type|id|content|`.
Parse it by `length`, because the content can contain `|`.
Handle these entry types:

| Type | Handling |
|---|---|
| `hiddenField` | Update the stored hidden fields. |
| `updatePanel` | Parse the HTML for the two time labels and the bulletin. |
| `pageRedirect` | The session has expired: log in again. |
| `error` | An error. Log it, and retry on the next tick. |
| *(none of the above)* | The session has expired too: log in again and load the page. |

**Dropped session without a redirect:** once the server drops the session, the Refresh postback can keep answering HTTP 200 with about 2 KB that is not an update at all, while a plain GET of a page gets the 302 to `/Login`. Trusting that answer would keep the position of the page loaded earlier (e.g. the bus parked at school) for the whole period. So an answer with no `updatePanel`, `hiddenField`, `pageRedirect` or `error` counts as a dropped session; its title and first words are written to the Log.

**Session hints.** The portal is a browser page with a server session, not an API, so the app never trusts a session it hasn't seen working recently. This keeps the checks reliable:

| Hint | Kind | What the app does |
|---|---|---|
| 302 to `/Login`, `pageRedirect`, an answer that is no update, a page without the student list | Certain | Log in again at once, load the page, retry the check |
| A new `ASP.NET_SessionId` value, or `.ASPXAUTH` cleared or expired, in any answer's cookies | Certain | Same ("session lost: …" in the Log) |
| Start of a watching period (no run watched before it) | Certain enough | Log in again before the first check |
| No request for 5 minutes (between periods, or Android pausing the app) | Certain enough | Log in again before the next request |
| A bus with no "updated" time, or the same "updated" time twice while more than 90 s behind the clock, 2 checks in a row | Suspicious | Log in again and load the page, at most every 5 minutes |
| No network with internet access (Android) | Phone | Status "Waiting for network", no request, no login; the check runs again 30 s later |
| A request that never reached the portal (address lookup failed, timeout, connection refused) while Android says online | Phone | Status "Network problem, retrying"; the next check is the plain Refresh again, and only a second network failure in a row loads the page again |

**Data age on screen:** a position whose "updated" time is more than 2 minutes behind the phone's clock gets "updated N min ago" in its status line, and one with no "updated" time gets "not live"; the line is red on the bus card and the map (errors, "Waiting for network" and "Network problem, retrying" too). The tracking notification shows the same words, without color. "GPS h:mm" (the bus's own fix) stays as it is: an old one is normal for a parked bus.

**Fields used**

| Field | Content |
|---|---|
| `…$hfBusLocation` | `[{"Latitude":..,"Longitude":..,"Label":""}]`. This is empty when no vehicle is assigned. |
| `…$hfBusStopLocations` | `[{"Latitude":..,"Longitude":..,"Label":"B101 SMP_PU"}]`. The label is the **run label**. |
| Labels in `UpdatePanel_Map` | "Updated Time" and "Latest Reported Time". The reported time is the GPS fix time, and it only changes when the bus moves. The updated time is simply the server's clock when it answered the Refresh, not a fetch time: page loads 1–2 s apart make it step by 1 s, following the computer's clock second for second, about 40 s behind, while the reported time stays at the bus's last fix. Because the server's clock is slow, a fresh GPS time often shows *later* than the updated time. |
| `lblBulletin` (in `UpdatePanel_Bulletin`) | When no vehicle is assigned: "Information about the vehicle associated to your child's transportation is unavailable at this time. Please try again later." Show it **verbatim**. |

**Cost and cadence**
- Each refresh is about 13 KB up and 24 KB down.
- GPS fixes arrive every 19–40 s, and the bus moves 200–450 m between fixes.

### 2.3 Schedule (ChildTransportInfo)

`GET /Subscriptions/ChildTransportInfo` returns the information for the currently selected student. It is about 106 KB, so fetch it once a day, not on every poll.

- The repeater labels hold one row per stop:
  - `lblStopType`: AM Pickup, AM Dropoff, PM Pickup or PM Dropoff
  - `lblArrivalValue`: the scheduled time
  - `lblDetailLocationValue`: the stop address
  - `RunRouteInfo`: route and run
  - `lblOperatorValue` and `lblEffectiveDateValue`
- `hfTransportationPosition` holds the stop coordinates with their scheduled times.
- `hfAddressPosition` is the **home** address, not the stop. Don't use it.

The school positions come from the portal's SchoolInfo page, whose school list is matched by name (DESIGN.md §5.3).

### 2.4 Transportation alerts

The endpoints are:
- `POST /Alerts.aspx/GetBusNotifications`, used by the app
- `GetGeneralNotices` and `GetSchoolNotifications`, kept as optional extras

Each is called with `Content-Type: application/json`.

- **Body:** `{alertCondition: {RangeType: ""}, dataTableData: {draw: 1, start: 0, length: 100, columns: [], order: [], search: {value: "", regex: false}, SortFieldName: "RouteRun"}}`. The page sends `""` for Today (it returns today's rows); `"1"` means Future.
- **Response:** `{d: {recordsTotal, data: [{AppliesTo, RouteRun, Zone, Operator, Action, AffectsSchools, TransfersSchools, Comment, CreateTime, CreateTimeDisplay}]}}`.
- **A real example:** two alerts for one bus, a second one replacing the first as the delay grew.
  - `RouteRun`: `B102 (B102 XYZ_ABC_PU)`, the bus number, then the run's own name in brackets.
  - `Action`: `Delayed 15 minutes from original time`, then `Delayed 30 Minutes from original time` (with trailing spaces).
  - `Comment`: the operator's text, in English then French, sometimes with a line break.
  - `CreateTime`: `/Date(1793878581250)/`; `CreateTimeDisplay`: the same moment as text, the date then `7:36 AM`.
  - `AffectsSchools`: `School A ,School B`.
- **Cost:** about 2 KB up, about 100 B down when empty, about 50 ms.
- **Use:** called once per round of checks while a run is watched (DESIGN.md §7.1). What the app does with a notice's text, such as extending the period on a delay, is in DESIGN.md §7.3.
  - **Matching:** the first word of `RouteRun` equals the run's bus number, whole word and ignoring case, so `B10` never matches `B102`.
  - The bracketed run name (`…_PU`) isn't mapped to AM or PM; the notification shows the whole `RouteRun` and the time the notice was posted.
  - **Only the newest notice counts,** because a newer notice replaces the older ones for the same bus, e.g. "Delayed 30 minutes" posted 8:02 replaced "Delayed 15 minutes" posted 7:36. The newest is the one with the latest `CreateTime`; the page lists notices by run, not by time, so its order means nothing. Older notices are logged, never rung.
  - One notification per run: a newer notice takes the older one's place in the notification shade instead of adding a second one.
  - A notice sounds once: an id (`CreateTime` + `RouteRun`) is kept in the app's storage, so a restart doesn't sound it again. A newer notice for the same bus has a new `CreateTime` and sounds.
