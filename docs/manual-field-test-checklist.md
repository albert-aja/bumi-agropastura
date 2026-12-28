# Manual Field Test Checklist (10-Minute Smoke Test)

Quick manual verification pass to run on `main` after merges involving web routes, offline sync, or database migrations. Documentation only — no code, SQL, or test changes.

## 1. Web (Browser as `owner`)

- [ ] Open **Audit Log** (`#/audit-log`), apply a filter, and confirm entries load cleanly.
- [ ] Open **Zones → Snapshots**, verify **Zone Diagnostics** renders, and click a result to open `TraceDrawer`.
- [ ] Open **Fertilizer**, dispatch a reservation, and confirm it records cleanly.
- [ ] Toggle a module in **Modules**, navigate across several lazy-loaded pages, and confirm zero runtime errors in the browser console.
- [ ] Open **Aquaculture**, copy `CATFISH`, set water limits, move a cohort, log an out-of-band reading, and confirm the water-limit alert opens and resolves when a good reading is logged.

## 2. Mobile (Physical Android/iOS — Offline Sync)

- [ ] Turn on Airplane Mode.
- [ ] Log one **Aquaculture water reading** leaving oxygen blank and typing `0` for NH₃.
- [ ] Log one **Field report** with a photo.
- [ ] Turn signal back on, confirm sync finishes with zero duplicates, and verify both records appear on the Web screens.

## Run log

| Date | Tester | Web Pass/Fail | Phone Model & OS | Notes |
|---|---|---|---|---|
| YYYY-MM-DD | | Pass / Fail | | |
