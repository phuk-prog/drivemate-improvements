# DriveMate navigation layout: analysis from device screenshot (v2.3.26)

Scope: the active-route screen on Android, with TomTom key saved. Privacy: no home or customer addresses in this repo; refer to places generically.

## What the screenshot shows
- Route is drawn and working with the key. Earlier "No matching destinations" was a search/region problem, not this screen.
- Top banner "POSITION UNCERTAIN / GPS accuracy too low · 58 m" fills about a third of the map.
- Bottom card shows "— —" and "— arrive —" placeholders while GPS is weak. The dashes read as broken, not as "waiting".
- Two status chips compete: "GPS weak" (left, over the map) and "GPS accuracy too low" (banner). Same fact, shown twice.
- Five floating round controls on the map (compass, recenter, music, sound, speed). Right-hand stack is crowded and the speed roundel sits alone bottom-left.
- Destination flag label is truncated ("4 Menai Grove, Cheadle, SK8…"), so the postcode is cut off.
- Units are mixed: speed in mph, recent-list distance in yd.
- Footer reads "Estimate · no live traffic", which is accurate and good, but sits under dashes.

## Why it looks unchanged
Earlier fixes (roundel offset, drive button size, footer wording) are on the Drivemate-build branch `ui-fixes-screenshot-review`, which has not been merged. Check the build's commit hash against that branch before judging the layout.

## Recommended changes (priority order)
1. Merge the status: show one GPS status line, not a banner plus a chip. Keep the banner only when guidance is suspended.
2. Replace dashes with "Finding GPS…" or the last known ETA marked as old, so the card never looks empty.
3. Shrink the position banner to one line, or move it under the top bar.
4. Group floating controls: keep recenter and compass; move music and sound into the More sheet or a single toggle.
5. Let the destination label wrap to two lines so the postcode shows.
6. Use one unit system per screen (mph and miles, or km/h and km).

## Known gaps (not layout)
- Offline route without a TomTom key is still unproven on a phone; test on an emulator with a seeded region.
- Postcode/address search without a key depends on the phone's GPS choosing an installed region; the failing test used `uk-12-11-2-2`.
- Speed-limit and lane data belong in Drivemate-map, not here.

## Where each change lives (Drivemate-build)
| # | Change | Likely file |
|---|---|---|
| 1 | One GPS status line; drop duplicate chip | `MainActivity.java` (position-uncertain banner and "GPS weak" chip) |
| 2 | "Finding GPS…" instead of dashes on the card | `MainActivity.java` (ETA/arrive text while `route` is estimated) |
| 3 | One-line position banner | `MainActivity.java` (`suspendPositionGuidance` text) |
| 4 | Group floating controls | `MainActivity.java` (music, sound, recenter, compass buttons) |
| 5 | Destination label wraps to two lines | `MainActivity.java` (flag label / `destinationInput` size) |
| 6 | One unit system per screen | `NavigationUnits.java`, `RouteChoices.java` |

## Order of work
1. Confirm which commit the phone runs against `ui-fixes-screenshot-review`.
2. Make changes 1 to 3 on a branch in `drivemate-build` (smallest visible wins).
3. Only then 4 to 6, after a device check.
