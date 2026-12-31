# Mobile Maps, Media and Reports Design

Date: 2026-12-30
Source: the "Offline map packs, map pins & media/report polish" item in [about_project.md §4.2](../../../about_project.md#s-4-2)
Migration: none

## Why

Field crews work where the signal is weak. They should still be able to see where they are on a map, look at photos, and read past reports. (The reason is our reading of the backlog item, stated to the product owner and not corrected.)

## Goals

1. Any photo in the app opens full screen and can be zoomed.
2. Submitted reports can be listed and read on the phone, in English or Indonesian, including without a connection.
3. The farm map shows where open alerts and open work orders are.
4. Device health and farm comparison have small phone screens.
5. The phone uses the same typefaces as the web app.
6. A farm's background map can be downloaded and used without a connection.

## Non-goals

- No satellite or terrain imagery offline.
- No editing or voiding of reports on the phone.
- No route finding or address search.
- No new water, health or benchmark calculations; the screens show what the server already returns.
- No comparison trends on the phone; those stay on the web.

## Background map: approaches considered

| Approach | Trade-off | Result |
|---|---|---|
| Open street map data, cut per farm by our server | Roads, rivers, buildings and place names; no satellite photo; no tile fee; we host the source file | **Chosen by the product owner** |
| Paid satellite provider that permits offline use | Real imagery offline; needs a contract and a running budget | Not chosen; can be added later as another pack type |
| Save the tiles the app shows today | Cheapest to build, but the owners' terms do not appear to allow it | Ruled out |

What the terms say:

- The [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/) does not permit offline use of `tile.openstreetmap.org`.
- Esri's [terms summary](https://downloads2.esri.com/arcgisonline/docs/tou_summary.pdf) limits offline basemap use to Esri packages in Esri software. The summary is old; the current agreement was not read.
- [Protomaps](https://docs.protomaps.com/basemaps/downloads) publishes ready-made OpenStreetMap vector maps as an "Open Database License Produced Work (OpenStreetMap attribution required)". It asks users to copy the file to their own storage instead of linking to it.

The Protomaps pages we read do not specifically discuss copying extracts to phones. Confirm this before the offline map slice is released.

## Behaviour

### Photos and reports
- Tapping a photo thumbnail opens a black full-screen viewer with pinch zoom, swipe between photos, and a position such as "2 / 5".
- A server photo is saved on the phone when it is first opened. Without a connection, a photo that was never opened shows "Connect once to see this photo", not a broken image.
- The report list shows waiting reports first, then sent reports, newest first. The 50 most recent sent reports stay readable offline, with the time they were loaded.
- Report detail shows every question of the form version that was used. An unanswered question shows "Not answered". Numbers are never filled in with 0.
- Users see "You" for their own reports and "Another member" for the rest.

### Map pins
- One pin per zone, coloured by the worst item in it, with a count. It is drawn at a point that is always inside the zone.
- Field operators see their own and unassigned work orders; supervisors and above see all. Alerts follow the list already on the phone.
- Tapping a pin lists its items; tapping an item opens it.
- Items without a zone, or whose zone has no shape, are counted in a line of text. They never get an invented position.

### Device health and farm comparison
- Device health: serial, place, last seen, battery voltage, battery days left, and whether service is due. Devices needing service come first, then silent ones.
- Farm comparison: one card per farm with alerts per 100 ha, water-stressed share, silent-sensor share and data completeness. It is offered to supervisors and above who can open at least two farms. There is no ranking and no "best farm".
- Missing values show `—`. Both screens show when the data was loaded and work from the saved copy when offline.

### Typefaces
- Plus Jakarta Sans for text; Fraunces for the sign-in headline.
- Number columns must stay aligned. If Plus Jakarta Sans has no equal-width digits, numbers keep Inter.

### Offline map
- One pack per farm, covering the mapped farm plus 2 km on each side.
- The size is shown before the download. Mobile data requires an extra confirmation; Wi-Fi does not.
- A pack can be updated or deleted. A failed or cancelled download leaves the previous pack working.
- Offline mode shows the pack if there is one. Without a pack it shows today's plain background with the farm shapes.
- "© OpenStreetMap contributors" is always visible on this map.
- Signing out removes all packs and saved photos.

## Failure rules

- A 403 from the server removes the saved copy of that data. Any other failure keeps it and shows its age.
- If the server has no map source configured, the app says offline maps are not set up. Nothing else changes.

## Left to the builder

Card layout, icon choice and animation, within the existing `Bumi*` widgets.

## Licence status

Protomaps documentation allows cutting regional extracts with its command line tool and asks users to host their own copy; OpenStreetMap attribution is required and the data is under ODbL. It does not say whether copying extracts to phones is allowed. The owner decided to build the feature and to confirm this before release.
