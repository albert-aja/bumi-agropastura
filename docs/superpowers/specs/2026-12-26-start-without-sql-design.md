# Start without SQL, slice A: setup code, wizard, getting-started list

Date: 2026-12-26. Task: `about_project.md` §4.4. Status: approach approved ("One-time code"). Items marked *(my call)* were not discussed.

## Why

Today a company, farm, block, zone, crop batch, pump or line can only be made with SQL. A customer must be able to start alone. The [business horizons roadmap](../plans/2026-12-26-business-horizons-roadmap.md) asks for this in Gate 0, before any H2 work.

## Slices of §4.4

| Slice | Jobs |
|---|---|
| **A. Start** (this document) | setup wizard, getting-started list |
| **B. Team** | close S2, team page, display name, module switches |
| **C. Control** | audit log page, calculation settings, company profiles |
| **D. Later** | SMS sign-in, Excel import, demo farm |

Each slice gets its own branch, design and plan.

## Approaches

| Way in | Trade-off |
|---|---|
| **One-time code (picked)** | We run one command per customer. Strangers stay out, no abuse checks needed |
| Open sign-up | No work for us, but needs rate limits (S6) and abuse checks first |

## What the user meets

1. We run a command and get a code such as `K7QF-2MXR-9TBD`. We send it to the customer.
2. The customer signs in. With no company, the only screen is "Enter your setup code" plus the company name. They become `owner`.
3. The wizard goes on: **Farm → Blocks → Zones → Crops → Water**.
4. Every step saves at once. Closing the page loses nothing; the wizard opens at the first step that is still empty.
5. Today shows a short list until the farm has a location, a soil water start value, a device and a reading.

## Rules

- **Code:** 12 characters, single use, valid 14 days *(my call)*. Only its SHA-256 hash is stored. Case, spaces and dashes do not matter. The same person sending a used code again gets the same company back, so a lost reply does no harm.
- **Sign-in account:** still made in Supabase by us. Inviting people belongs to slice B.
- **Rights:** only an owner adds a farm. Owner or manager (scope `crop`) does the other steps. The list on Today is for supervisors and above.
- **Farm:** code, name, time zone from a list of the four Indonesian zones *(my call)*, optional location picked on a map or typed. The server refuses a time zone that Java or PostgreSQL does not know (R1).
- **Blocks:** code, name, optional area. May be skipped; a zone does not need a block.
- **Zones:** code, name, optional block, soil template, and either a typed area or a drawn border. A border gives the area; a typed area wins if both are given. A file import can also create zones: one soil template for the whole file, code and name from the file. Overlapping borders are refused, as on the map today.
- **Soil only:** zones without soil (hydroponics) are not offered. The zone list on the server cannot read them yet (D12).
- **Crops:** zone, crop template, growth stage, start date. The date may not be in the future, because nothing turns a planned crop into an active one. A zone that already has a planned or active crop is refused. Only templates whose stages all have a crop factor (`kc`) are offered; without it no water result can be calculated.
- **Water:** pump, manifold, line, flow in L/min and the share per zone. Pump and manifold are new or already there. Shares of one line add up to at most 1. Saved together or not at all. Can be skipped.
- **Advisory only:** these are records. Nothing starts or stops a pump.
- **Language:** English and Bahasa Indonesia, all text in `en.ts` and `id.ts`. Server refusals carry a code and are translated.

## Not included

Editing or deleting blocks, zones and lines; phone screens; invitations; inventing crop or soil values; a second company in the web for someone who already has one.

## Known limits

- The restricted database role (`BUMI_DB_RLS_ROLE`, off by default) may not create a company. S4 must solve this before the role is switched on.
- Undoing a file import removes the borders but keeps the zones it created.
- Template values are placeholders until an agronomist confirms them (A1).

## Success

On a database with migrations and no seeds, a person with a sign-in and a code reaches a farm with a zone, crop and water line that the nightly calculation picks up, with no SQL.
