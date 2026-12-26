# Vaccination and Movement Papers: Design

Date: 2026-12-26. Status: approved by the user on 2026-12-26, with sales blocked unless they come from a trip. Source: `about_project.md` §4, "Vaccination and movement: PMK and LSD schedules, due lists, movement permit documents."

"My call" marks a choice made by the writer, not by the user. The user can change any of them.

## 1. Intent

Tell farm staff which animals need a PMK (foot and mouth disease) or LSD (lumpy skin disease) shot and when. Keep the papers for moving animals off the farm in one place, and print an animal list with shot history to take to the vet office.

Reading of the why, stated to the user and not corrected: no shot is missed, and no truck leaves without its papers.

### Goals
- A supervisor opens one list and sees overdue, due soon and unknown.
- A crew member records shots on the phone without signal.
- A supervisor sees which papers a trip still lacks before the truck leaves.
- The vet office gets a clean printed list; nobody retypes ear tags.

### Not in this job
- Sending or reading data from iSIKHNAS.
- Diseases other than PMK and LSD. The tables must not make a third one hard to add.
- Vaccine stock and cold chain.
- Issuing, signing or numbering official certificates. Only the veterinary authority can.
- Push or WhatsApp messages.

### What would make this a failure
- The app shows a due date worked out from a guess.
- The app states a rule as law when nobody checked it.
- A printed page looks like an official certificate.
- An old phone app version can no longer send its records. The one exception is a live-animal sale, refused on purpose (§5.2).

## 2. Approaches

| Way | Trade-off | Result |
|---|---|---|
| **Track and print:** store papers, check them, print an animal list | one more page to build | **picked by the user** |
| Track only: same store, no print | smaller, but staff retype the list for the vet office | not picked |

How shots are stored (my call):

| Way | Trade-off | Result |
|---|---|---|
| **Detail rows beside the existing herd event** | one extra table; one ledger stays | picked |
| More columns on `livestock_events` | one row cannot name many animals | no |
| Separate vaccination log | two places for the same shot | no |

## 3. What exists today

- `livestock_events` is append-only and already has type `vaccination`, with free-text `item`. No disease, dose or animal. `HerdEventService.validate` refuses `animalId` on it.
- `lvs_animals` holds tagged animals: birth date (may be empty), `dam_id`, herd, status. `(farm_id, tag)` and `(organization_id, rfid)` are unique. A herd may also hold untagged heads.
- `LivestockService.headEvent` (sale, cull) and `move` (herd to herd on one farm) already refuse to act during quarantine or a withdrawal period.
- `attachments` takes JPEG and PNG for fixed subject types, on the server's disk.
- `FertilizerExpiryAlerts` shows the pattern for an hourly check that raises and closes farm-level alerts.
- `LabelsPanel.tsx` prints with `window.print()` and print CSS.
- The phone already downloads herds and tagged animals for offline use.

## 4. Part A: shots and due list

### 4.1 Schedule
One schedule per farm and disease. Each saved version is immutable, with a start date; the newest one started applies.

Fields: species covered, first age (days), first age when the mother was vaccinated (days), gap to dose 2 (days, empty = single dose), repeat (days), meat waiting days (may be empty), vet's name, vet confirmation date.

The app offers these **drafts**. A draft gives no due dates. A manager edits it, enters the vet's name and date, and turns it on.

| | PMK draft | LSD draft |
|---|---|---|
| Species | cattle, buffalo, goat, sheep, pig | cattle, buffalo |
| First age | 90 days | 0 (any age) |
| First age, vaccinated mother | 90 days | 180 days |
| Gap to dose 2 | 28 days | none |
| Repeat | 180 days | 365 days |
| Meat waiting days | empty | 21 |

Where the numbers come from:
- PMK: Ditjen PKH field guide 2025 gives about 3 months, then 3–4 weeks, then about 6 months. A ministerial decision gives 4–5 weeks for dose 2. 28 days fits both. **These came from search summaries; the full papers were not read.**
- LSD: Ausvet sheet 2023, read directly. Lumpyvax and Mevac: repeat 12 months; any age if the mother is unvaccinated, 6 months if vaccinated; meat wait 21 days (Lumpyvax, South Africa; the Mevac figure was not checked). The sheet lists cattle only; buffalo is my call.

The screen shows a source line and "confirm with your vet" next to every draft.

### 4.2 Recording a shot
Form fields: herd, disease, dose (first, second, repeat), vaccine brand, batch number, vaccine expiry (optional), given on, given by, meat waiting days (filled from the schedule, editable), note. Then either tagged animals or a count of untagged heads. A herd with both can record both in one go.

- Saved as one `vaccination` event plus a detail row and one row per named animal, in one transaction, with the client UUID making retries safe.
- Refused: an animal not known to this farm, or that had died or left before the shot date; untagged heads above the untagged head count on that day; a future date; a species the disease does not cover.
- **Late sync (my call):** an animal that was moved, sold or died *after* the shot date is still accepted, since the shot is real. If it now stands in another herd, the meat waiting period holds that herd too. If it was already sold, the existing withdrawal audit flags the sale. One refused animal refuses the whole record; it goes to the phone's conflict list, where the crew takes that tag out and sends again.
- Expired vaccine on the day given: saved, with a warning shown. The shot happened; the record must say so.
- **Shots given before the animal came to this farm:** marked "given elsewhere", with the source paper named in the note. They count for due dates and add no meat waiting period on the herd.
- **Old free-text shots, and shots from old phone versions:** still accepted, shown as "disease unknown". A supervisor can add the detail once.
- **Mistakes:** a supervisor voids a detail with a reason. It stops counting for due dates and stays visible. The herd event is never changed, so its waiting period stays (safe side).
- Waiting period: existing rule, whole herd held. The form says so before saving.

### 4.3 Working out due dates
Dates are the farm's calendar days. Only non-voided shots count.

**Tagged animal, per disease:**
1. No shot, birth date known: due at birth date + first age. Use the vaccinated-mother age if the recorded mother had a shot of that disease before the birth. If the mother is not recorded, or has no recorded shot of that disease before the birth, use the later of the two ages and show "mother unknown": a missing record does not prove that she was not vaccinated.
2. No shot, no birth date: **unknown**.
3. Last shot is dose 1 and the schedule has a dose 2: due at that date + gap.
4. Otherwise: due at last shot + repeat.

The dose the crew picked is trusted. The app pre-fills it from history. A due dose 2 stays due, however late; the app does not restart the course, but shows how late it is.

**Untagged heads:** one row per herd and disease. The app splits the untagged heads into groups; each group has a next dose and a next date, or "history unknown" (my call):
- A shot moves that many heads into a new group with the next dose and date. It takes heads whose turn it is first (that dose, due within 14 days of the shot), then heads with unknown history, then others, earliest date first.
- Before each shot, and today, the groups are matched to the real untagged head count. New heads are births, due at birth date + the later of the two first ages (the mother is not known), or else unknown. When heads leave, the app does not know which ones, so it takes them from the group with the latest date. A late group never shrinks by a guess.
- The row shows the most urgent group. Overdue if any group is late, with the oldest late date. Otherwise partly done if some heads are unknown and others are not, unknown if all are. Otherwise the earliest next date.
- "18 of 25 heads" = heads neither late nor unknown, out of all untagged heads except newborns still too young.
- Limits: if some heads leave and as many others come in on days with no shot between, the app cannot see it. Tagging or selling the late heads themselves can leave the row late until the next full-herd shot. Both can be cleared by a supervisor with a postpone.

**Giving a tag to an untagged head:** neither app has a form to register a tagged animal today, so part A adds a small one on the web. If the herd has untagged rounds, the form it asks which of them this head was in. Those shots then count for the animal. No answer: the animal shows as unknown, not overdue. The app never copies the herd's round by itself (my call).

**States:** overdue (before today), due soon (today to 14 days), partly done, unknown, postponed, up to date.

**Postpone:** a supervisor can set an animal or a herd row aside until a date with a reason (sick, recovered, vet's advice). It returns by itself on that date.

Dead, sold, culled and moved animals leave the list.

### 4.4 Screens
Web, Livestock page, new tab "Vaccination":

```
Vaccination                      [Record shots] [Schedules]
Overdue 12 | Due soon 40 | Partly done 1 | Unknown 7
Disease [All v]  Herd [All v]  Show [Needs action v]

Disease  Animal/herd    Dose    Due          State
PMK      BA-0142 Herd A second  12 Dec 2026  14 days late
PMK      Herd C untagged repeat 26 Dec 2026  18 of 25 heads
LSD      BA-0201 Herd B first   -            Birth date missing
```

Selecting rows of one herd, disease and dose opens the form filled in. With no schedule turned on, the tab says so and links to Schedules.

Qurban stays as it is, on its own tab.

Phone: "Vaccination due" in the livestock group, readable offline from the last sync with the sync time shown. The health form gets the new fields when "vaccination" is picked. A shot waiting to sync marks its animals "recorded, not sent". The server's due dates are the only ones; the phone does not work them out.

### 4.5 Alerts
Hourly, one live alert per herd and disease, code `VACCINATION_DUE`. WARNING when anything is due within 14 days or partly done, CRITICAL when anything is overdue. Details hold counts, not animal lists. It closes when nothing is due. Unknown and postponed rows raise no alert. Text in both languages. Farm admins without the livestock module get none.

## 5. Part B: trips and papers

### 5.1 The rules, as read
Permentan 17/2023, read directly (articles 3, 4, 14, 27):

| Route | Papers |
|---|---|
| Between regencies, one province | veterinary certificate from the sending regency; entry letter from the receiving regency |
| Between provinces | veterinary certificate from the sending province; entry letter from the receiving province; exit letter from the sending province |
| To another island | veterinary certificate from the sending province or regency; plus animal quarantine steps under quarantine law |
| Inside one regency | these articles name none; the health letter (SKKH) is offered as optional |

The certificate covers one shipment, at most 30 calendar days from issue. It names animal type, count, sender, receiver, inspection place, vehicle type and letter numbers.

Not checked: exceptions in the regulation, later changes to it, local rules, and PMK zone rules such as quarantine circular 38/2025. The screen shows the regulation name and "ask your local vet office; rules can change". A supervisor can add any other paper to a trip.

### 5.2 A trip
Fields: purpose (sale, slaughter, own farm, there and back), route type (the table above, picked by the user), destination name, address, regency and province, vehicle type and plate, driver, planned date, note. Animals: tagged ones, and untagged heads per herd, from one or more herds of one species.

States: `draft` → `left` → `closed`, or `draft` → `cancelled`. Only a draft can be edited. An animal can be on one open trip at a time.

**No sale without a trip (the user's decision):** once part B is live, a sale is recorded only by a trip that leaves. This holds for every sale, also inside one regency, where the trip simply needs no papers. Missing papers still only warn (§5.4). Culls and deaths need no trip. Sales already recorded stay as they are.

How the block works (my call):
- The server refuses a `sale` head event and a live-animal `output` that do not come from a trip, with a clear reason in both languages.
- The phone's output form drops "live animal" and says that a supervisor records sales as a trip.
- A sale already waiting on a phone, or sent by an old phone version, is refused into the phone's conflict list. It is not lost: the supervisor makes a trip with the past leaving date, then the crew discards the waiting record.

If an animal on a draft trip is sold, dies or changes herd another way, the draft flags it and cannot leave until it is taken off. While an animal is "away" on a there-and-back trip, sale, cull and herd moves are refused; a death is allowed.

### 5.3 Papers
Per paper: type, number, issuer, issue date, valid until, photos (JPEG or PNG). The certificate's end date is filled as issue date + 30 days and cannot be later. Other end dates are typed from the paper, or left empty, shown as "no end date given".

Each needed paper shows: missing, valid, or expired. The draft checks against the planned date; leaving checks against the real leaving date. A certificate number already used on another trip that left is flagged, since it covers one shipment.

### 5.4 Leaving
A supervisor presses "Mark as left" and confirms the date and the animals. The date may be today or earlier, never later. Quarantine, waiting period, head count and papers are checked for that date; an animal's herd and status are checked as they are now.

- **Blocks:** herd under quarantine; for every purpose except "there and back", also a withdrawal period; animal no longer active or not in the herd; not enough untagged heads. These use the existing checks.
- **Warns only:** missing or expired paper, reused certificate, late or unknown shots. The supervisor confirms; the warnings, person and time are kept on the trip.

Then, in one transaction and once only:

| Purpose | Records |
|---|---|
| Sale, slaughter | a `sale` for each tagged animal and untagged heads per herd, linked to the trip; trip closes |
| Own farm | `transfer_out` at the sending farm; animals get the new status `moved`; trip waits for arrival |
| There and back | no head change; animals show "away"; a supervisor closes the trip on return |

**Arrival at an own farm** (same organization): a supervisor there sees "Arriving", picks a herd per species and confirms the heads that came. The app records `transfer_in`, registers tagged animals again there with a link to the old record, and carries their shot history. Ear tag and RFID uniqueness then apply to active animals only, so an animal can come back to a farm it left and keep its tag: it gets a new active record linked to the old one. Only a tag worn by another active animal there must be changed. Animals that did not arrive are recorded as deaths on the way or as missing, with a reason, on the trip; they are not added.

**Truck came back, or wrong animals marked (my call):** a supervisor picks the animals and gives a reason. The app adds the heads back with a signed `adjustment` and gives tagged animals a new active record linked to the old one, with their shot history. The first record stays. For an own-farm trip this works only before arrival.

The Qurban page is unchanged. Selling a reserved animal also needs a trip.

### 5.5 Print
"Print animal list" on a trip opens a print page, A4, in Bahasa Indonesia by default, with an English switch.

```
DAFTAR HEWAN UNTUK PENGAJUAN LALU LINTAS
Bukan sertifikat resmi. Disiapkan oleh peternakan.
Asal: ...   Tujuan: ...   Kendaraan: ...   Rencana: ...
No  Eartag   Jenis  Kelamin  Umur   PMK terakhir      LSD terakhir
1   BA-0142  Sapi   Betina   26 bl  12-11-2026 dosis 2  belum ada data
Tidak bertanda: Herd C, 7 ekor
Jumlah: 8 ekor            Penanggung jawab: ____________
```

Missing facts print as "belum ada data" (no data), never blank or guessed. The line "not an official certificate" cannot be turned off.

### 5.6 Screens
Web, Livestock page, new tab "Trips": list with state, date, destination, heads and paper state; one trip view with animals, papers, print and leave. Phone: read trips and paper photos opened before, offline, for showing at a checkpoint; add paper photos. Creating and leaving are web only (my call).

## 6. Who can do what

All need the livestock module and, for writes, the livestock scope.

| Action | Lowest role |
|---|---|
| See due list, trips; record shots; add paper photos | field_operator |
| Postpone, void, name an old shot; make trips; mark left, arrived, closed | supervisor |
| Schedules | manager |

## 7. Constraints

- Project rules hold: farm-scoped routes, farm guard, row-level security, append-only facts, no silent defaults.
- All text in the localization files, English and Bahasa Indonesia.
- Retries never record twice (client UUID or `Idempotency-Key`).
- **Start after `merge/phase4` reaches main.** It changes `HerdEventService`, `LivestockService` and phone event handling. New writes must follow its hooks (events, withdrawal audit, pen recalculation).
- Migrations: `050` for part A and `051` for part B if still free. Numbers up to `049` are used across branches; check again before starting.
- Uncommitted work on `feat/new-web-menus` must land first. Build in a new worktree.

## 8. Order and proof

Part A ships and is usable alone. Part B follows; its shot warnings and print columns need part A.

Tests that must exist:
- Due dates: every rule in 4.3, edges at 0 and 14 days, farm time zone, voided and postponed.
- Untagged rounds: full, partial, late shots joining, heads moved in, newborns before and after first age, tagging a head with and without a round.
- Shot synced after the animal moved, was sold or died; shot dated after it left.
- Old phone payload still accepted.
- Shot refusals, and the same shot sent twice.
- Sale and live-animal output without a trip refused on both APIs; cull and death still accepted; a queued phone sale lands in the conflict list.
- Trip: papers per route, day 30 and 31, each block, each warning, leaving twice, two people leaving at once, arrival with a used tag, return to the first farm with the same tag, truck came back, past leaving date.
- One farm cannot see another farm's rows; arrival only within the organization.
- Alerts raise, change level and close.
- English and Indonesian keys match.

After each part, update `about_project.md`: explain it in §2, take it off the todo list.

## 9. Left to the builder

Table and route names, indexes, component split, exact wording, how the phone caches the list, and whether due dates are worked out in SQL or Java, as long as list, alerts and trip warnings share one implementation.
