# Pre-Production BA/UAT Baseline Scenario Matrix

This is the official list of business scenarios that must be run before Bumi Agropastura goes to production. It covers the web app, the phone app, offline sync, every role, and every module. It also decides when `bumi_api` may become the default database role.

It is documentation only. For a quick check after a merge, use the 10-minute [manual field test checklist](manual-field-test-checklist.md) instead.

- **Sections A–H** (`BA-01`–`BA-34`) are the agreed baseline.
- **Sections I–L** (`BA-35`–`BA-66`) were added to cover formulas, IoT, and the screens the baseline did not reach.
- Labels are the English ones in the app. Where a label differs from `about_project.md`, the app label is used.

## 1. Before you start

### 1.1 Environment

| Item | Requirement |
|---|---|
| Database | A **non-production** database with every file in `supabase/migrations/` applied, then every file in `supabase/seed/` in name order ([README](../README.md), section 1). Never load the seeds in staging or production. |
| Restricted role | Start the backend with `BUMI_DB_RLS_ROLE=bumi_api`. The default is blank, which skips row-level security, so **a result recorded without this setting does not count**. Save the setting and the build commit as evidence. |
| Modules | Aquaculture, Post-production, Commerce and Bioconversion are off by default. An owner turns them on in **Modules** before the run. |
| Web | `http://localhost:5173` or the test host, with the browser console open. Routes are `#/` plus the view ID in lower case, for example `#/auditlog`. |
| Phone | A physical phone with camera, GPS and NFC, built with `API_BASE_URL` pointing at the test server. No emulator for rows marked **Real Phone**. |

### 1.2 Test accounts

The seeds create four accounts. Their sign-in details are at the top of `supabase/seed/001_v1_dev_seed.sql`.

| Role | Account | Farms |
|---|---|---|
| `owner` | `owner@bumi.test` | every farm |
| `manager` | `manager@bumi.test` | every farm in the organization |
| `supervisor` | `supervisor@bumi.test` | Farm ALPHA only |
| `field_operator` | `operator@bumi.test` | Farm ALPHA only |

**Create these before the run; the seeds do not include them:**

- a `vet` on Farm ALPHA with scope `livestock`;
- an `agronomist` on Farm ALPHA with scopes `crop`, `water` and `sensors`. **Team** fills in only `crop` and `water`, so add `sensors` by hand;
- a second `field_operator` (Worker B) for `BA-05`;
- a supervisor with only the `livestock` scope for `BA-03`;
- a second organization with its own farm and manager for `BA-04`. Farm BETA belongs to the same organization, so the demo manager may open it.

### 1.3 How to record a result

- **PASS:** every expected result was seen, and no fail criterion was met.
- **FAIL:** any fail criterion was met. Link the defect in the evidence note.
- **BLOCKED:** the scenario could not be run, for example because hardware, a feed or a screen is missing. Write the reason.
- If only part of a row can be run, mark it **BLOCKED** and say which part passed.
- **Known gap** marks a difference between the baseline and the app found while writing this document. Section 3 lists them all.
- Two rules apply to every row: a blank value shows `—` and never `0`, and nothing in the app controls a pump, valve, feeder or other machine, or makes a payment.

**Role column:** "RLS" means the row must run with `BUMI_DB_RLS_ROLE=bumi_api`. "Seed" means the non-production demo data from 1.1 is loaded.

## 2. Scenario matrix

Each of the 66 parent stories has its own heading. Below it, the story is split into sub-cases numbered `BA-XX-NNN`, 734 in total. Testers record results on the sub-cases.

- **One check per sub-case.** Each has one role, one surface and one expected result. The preconditions of the parent story apply to all its sub-cases, including "RLS" and "Seed".
- **Order.** Run the sub-cases from top to bottom, because later ones may use records made by earlier ones. The story flow shows the whole path.
- **Story result.** FAIL if any sub-case is FAIL. Otherwise BLOCKED if any sub-case is BLOCKED. PASS only when every sub-case is PASS.
- **Known gaps.** A sub-case marked [KNOWN GAP] links to its note in section 3. The expected result is what the business wants, so the sub-case cannot pass until the gap is closed.
- **API paths** are written without the `/api/v1` prefix unless it is shown.
- **Database (RLS)** sub-cases are run by the QA lead on the database. Where a role is named, use the `bumi_api` role with that user's identity.

| Type | What it proves |
|---|---|
| _Positive_ | A permitted action works, or a figure is right. |
| _Refusal_ | A forbidden or unsafe action is refused, or something is correctly absent. |
| _Blank vs zero_ | A missing value stays `—` and is never treated as `0`. |
| _Repeat_ | Doing or sending the same thing again has no second effect. |
| _Unchangeable_ | History is kept and cannot be rewritten. |

### Section A — Sign-in, roles, specialist expiry and tenancy

<a id="ba-01"></a>

#### BA-01: Each role sees only its own menus

- **Surface:** Web, Mobile
- **Roles:** All 6 roles
- **Preconditions:** RLS, Seed, all modules on
- **Story flow:**
  1. Sign in on the web as each role and list the sidebar.
  2. Type `#/team`, `#/finance` and `#/auditlog` as `field_operator`.
  3. Sign in on the phone as each role; open **My Work → All Tools**.
- **The story fails if:** A hidden view opens by typing its address, a menu is missing for an entitled role, or a role sees another role's data.
- **Story result (26 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-01-001**<br>Owner sees the full web menu<br>_Positive_ | Web | `owner` | Sign in and list the sidebar. | All 39 views of section 4.1 are listed, including **Team**, **Modules**, **Watch Station**, and **Actuation** (when `iot_actuation` is enabled). | A view is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-002**<br>Manager web menu<br>_Positive_ | Web | `manager` | Sign in and list the sidebar. | Every view except **Team** and **Modules** is listed. | **Team** or **Modules** is shown, or another view is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-003**<br>Supervisor web menu<br>_Positive_ | Web | `supervisor` | Sign in and list the sidebar. | **Loss sign-off** and **Harvest check** are listed; Team, Modules, Finance, Company, Settings, Profiles and Audit log are not. | A manager or owner view is listed, or an entitled view is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-004**<br>Field operator web menu<br>_Positive_ | Web | `field_operator` | Sign in and list the sidebar. | Team, Modules, Finance, Company, Settings, Profiles, Audit log, Loss sign-off and Harvest check are absent; the other views are listed. | Any of the nine views is listed, or an entitled view is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-005**<br>Vet web menu<br>_Positive_ | Web | `vet` | Sign in and list the sidebar. | Only Livestock and Field guide are listed. | Any other view is listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-006**<br>Agronomist web menu<br>_Positive_ | Web | `agronomist`; scopes `crop`, `water`, `sensors` | Sign in and list the sidebar. | Only Zones, Zone comparison, Sensors, Watch Station (with `water_iot` enabled and a farm selected), Crops and Field guide are listed. | Any other view is listed, or one of the six is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-007**<br>Manager types the team address<br>_Refusal_ | Web | `manager` | Type `#/team`. | The page does not open. | Team data is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-008**<br>Manager types the modules address<br>_Refusal_ | Web | `manager` | Type `#/modules`. | The page does not open. | The module switches are shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-009**<br>Supervisor types the finance address<br>_Refusal_ | Web | `supervisor` | Type `#/finance`. | The page does not open. | Any amount is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-010**<br>Supervisor types the audit log address<br>_Refusal_ | Web | `supervisor` | Type `#/auditlog`. | The page does not open. | Any log entry is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-011**<br>Operator types the team address<br>_Refusal_ | Web | `field_operator` | Type `#/team`. | The page does not open. | Team data is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-012**<br>Operator types the finance address<br>_Refusal_ | Web | `field_operator` | Type `#/finance`. | The page does not open. | Any amount is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-013**<br>Operator types the audit log address<br>_Refusal_ | Web | `field_operator` | Type `#/auditlog`. | The page does not open. | Any log entry is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-014**<br>Vet types a crop address<br>_Refusal_ | Web | `vet` | Type `#/crops`. | The page does not open. | Crop data is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-015**<br>Agronomist types a livestock address<br>_Refusal_ | Web | `agronomist` | Type `#/livestock`. | The page does not open. | Herd data is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-016**<br>Operator calls the audit log<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-017**<br>Supervisor calls the audit log<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-018**<br>Owner phone tools<br>_Positive_ | Mobile | `owner` | Open **My Work → All Tools**. | **Supervisor Tools** is shown. | The group is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-019**<br>Manager phone tools<br>_Positive_ | Mobile | `manager` | Open **My Work → All Tools**. | **Supervisor Tools** is shown. | The group is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-020**<br>Supervisor phone tools<br>_Positive_ | Mobile | `supervisor` | Open **My Work → All Tools**. | **Supervisor Tools** is shown. | The group is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-021**<br>Operator phone tools<br>_Refusal_ | Mobile | `field_operator` | Open **My Work → All Tools**. | **Supervisor Tools** is not shown. | The group is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-022**<br>Vet phone tools<br>_Refusal_ | Mobile | `vet` | Open **My Work → All Tools**. | **Supervisor Tools** is not shown. | The group is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-023**<br>Agronomist phone tools<br>_Refusal_ | Mobile | `agronomist` | Open **My Work → All Tools**. | **Supervisor Tools** is not shown. | The group is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-024**<br>Phone tabs<br>_Positive_ | Mobile | `field_operator` | Look at the bottom tabs. | The tabs are My Work, Map, Alerts and Profile. | A tab is missing or extra. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-025**<br>Vet role name on the phone<br>_Positive_ | Mobile | `vet` | Open **Profile** and read the role. | The role reads as vet. | The role reads Field Operator. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-01-026**<br>Agronomist role name on the phone<br>_Positive_ | Mobile | `agronomist` | Open **Profile** and read the role. | The role reads as agronomist. | The role reads Field Operator. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-02"></a>

#### BA-02: An expired specialist loses all access

- **Surface:** Web, API
- **Roles:** `vet`, `agronomist`
- **Preconditions:** RLS, Seed; one vet visit and one soil test exist
- **Story flow:**
  1. Owner: **Team → Assign farm**, set **Access expires (optional)** a few minutes ahead, **Save assignment**. A past date is refused.
  2. Confirm access works, then wait until it expires.
  3. Call `GET` and `POST /farms/{farmId}/health/vet-visits` as the vet, and `GET /farms/{farmId}/zones/{zoneId}/soil-tests` and `POST /farms/{farmId}/soil-tests` as the agronomist.
  4. QA lead: query both tables directly as `bumi_api` with that user's identity.
- **The story fails if:** Any read or write works after expiry, or the session keeps working until sign-out.
- **Story result (17 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-02-001**<br>Set an expiry for a vet<br>_Positive_ | Web | `owner` | **Team → Assign farm** for the vet; set **Access expires (optional)** a few minutes ahead; **Save assignment**. | The assignment is saved with that expiry. | The expiry is missing or different. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-002**<br>Set an expiry for an agronomist<br>_Positive_ | Web | `owner` | Repeat for the agronomist. | The assignment is saved with that expiry. | The expiry is missing or different. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-003**<br>Past expiry date<br>_Refusal_ | Web | `owner` | Enter a past time in **Access expires (optional)** and save. | The save is refused. | The past date is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-004**<br>Vet reads before expiry<br>_Positive_ | API | `vet`, not expired | `GET /farms/{farmId}/health/vet-visits`. | The existing vet visit is returned. | The answer is refused or empty. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-005**<br>Agronomist reads before expiry<br>_Positive_ | API | `agronomist`, not expired | `GET /farms/{farmId}/zones/{zoneId}/soil-tests`. | The existing soil test is returned. | The answer is refused or empty. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-006**<br>Expired vet reads<br>_Refusal_ | API | Expired `vet` | Keep the same session; `GET /farms/{farmId}/health/vet-visits` after expiry. | The answer is `403`. ([wording note](#note-ba-02)) | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-007**<br>Expired vet writes<br>_Refusal_ | API | Expired `vet` | `POST /farms/{farmId}/health/vet-visits` with a valid body. | The answer is `403` and no row is added. | A visit is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-008**<br>Expired agronomist reads<br>_Refusal_ | API | Expired `agronomist` | Keep the same session; `GET /farms/{farmId}/zones/{zoneId}/soil-tests` after expiry. | The answer is `403`. ([wording note](#note-ba-02)) | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-009**<br>Expired agronomist writes<br>_Refusal_ | API | Expired `agronomist` | `POST /farms/{farmId}/soil-tests` with a valid body. | The answer is `403` and no row is added. | A soil test is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-010**<br>Expired vet at database level<br>_Refusal_ | Database (RLS) | Expired `vet` identity | Select from `vet_visits` as `bumi_api`. | 0 rows are returned. ([wording note](#note-ba-02)) | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-011**<br>Expired agronomist at database level<br>_Refusal_ | Database (RLS) | Expired `agronomist` identity | Select from `soil_tests` as `bumi_api`. | 0 rows are returned. ([wording note](#note-ba-02)) | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-012**<br>Expired vet on the web<br>_Refusal_ | Web | Expired `vet` | Reload `#/livestock` in the session that was already open. | No herd data is shown. | The page keeps working until sign-out. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-013**<br>Expired agronomist on the web<br>_Refusal_ | Web | Expired `agronomist` | Reload `#/crops` in the session that was already open. | No crop data is shown. | The page keeps working until sign-out. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-014**<br>Expired badge for the vet<br>_Positive_ | Web | `owner` | Open **Team** after the vet's expiry. | The vet shows the **Expired** badge. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-015**<br>Expired badge for the agronomist<br>_Positive_ | Web | `owner` | Open **Team** after the agronomist's expiry. | The agronomist shows the **Expired** badge. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-016**<br>Older vet records stay<br>_Unchangeable_ | Web | `supervisor` | Open the vet visit recorded before expiry. | The visit is still there with the vet's name. | The record or the name is gone. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-02-017**<br>Older agronomist records stay<br>_Unchangeable_ | Web | `supervisor` | Open the soil test recorded before expiry. | The test is still there unchanged. | The record is gone or changed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-03"></a>

#### BA-03: A livestock-only supervisor stays in livestock

- **Surface:** Web, Mobile, API
- **Roles:** `supervisor`, scope `livestock` only
- **Preconditions:** RLS, Seed; aquaculture on
- **Story flow:**
  1. Check the web menu and the phone's **All Tools**.
  2. Call the harvest, aquaculture and inventory routes with this user.
  3. Open **Production lots** and look for crop and `AQU-` lots. Request one by ID through the API.
- **The story fails if:** Any crop or aquaculture record, including an aquaculture lot, can be read or changed.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-03-001**<br>Livestock works<br>_Positive_ | Web | `supervisor`, scope `livestock` | Open **Livestock**. | The herds of Farm ALPHA are shown. | The page is refused or empty. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-002**<br>Web menu hides other domains<br>_Refusal_ | Web | `supervisor`, scope `livestock` | List the sidebar. | Crops, Aquaculture and Inventory are absent. | Any of the three is listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-003**<br>Phone hides other domains<br>_Refusal_ | Mobile | `supervisor`, scope `livestock` | Open **All Tools**. | Crop, aquaculture and inventory tools are absent. | Any of them is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-004**<br>Crop API read<br>_Refusal_ | API | `supervisor`, scope `livestock` | `GET /farms/{farmId}/harvest-reports`. | The answer is `403`. | Any report is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-005**<br>Crop API write<br>_Refusal_ | API | `supervisor`, scope `livestock` | `POST /farms/{farmId}/harvest-reports`. | The answer is `403` and nothing is stored. | A report is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-006**<br>Aquaculture API read<br>_Refusal_ | API | `supervisor`, scope `livestock` | `GET /farms/{farmId}/aquaculture/cohorts`. | The answer is `403`. | Any cohort is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-007**<br>Aquaculture API write<br>_Refusal_ | API | `supervisor`, scope `livestock` | `POST /farms/{farmId}/aquaculture/cohorts`. | The answer is `403` and nothing is stored. | A cohort is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-008**<br>Inventory API read<br>_Refusal_ | API | `supervisor`, scope `livestock` | `GET /farms/{farmId}/inventory/stock`. | The answer is `403`. | Any stock is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-009**<br>Inventory API write<br>_Refusal_ | API | `supervisor`, scope `livestock` | `POST /farms/{farmId}/inventory/receipts`. | The answer is `403` and nothing is stored. | A receipt is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-010**<br>Lots list is filtered<br>_Refusal_ | Web | `supervisor`, scope `livestock` | Open **Production lots**. | No crop lot and no `AQU-` lot is listed. | A lot of another domain is listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-011**<br>Crop lot by ID<br>_Refusal_ | API | `supervisor`, scope `livestock` | `GET /farms/{farmId}/lots/{lotId}` with a crop lot ID. | The lot is refused. | Any lot detail is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-03-012**<br>Aquaculture lot by ID<br>_Refusal_ | API | `supervisor`, scope `livestock` | `GET /farms/{farmId}/lots/{lotId}` with an `AQU-` lot ID. | The lot is refused. | Any lot detail is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-04"></a>

#### BA-04: One customer cannot reach another

- **Surface:** Web, API
- **Roles:** `manager` of organization 1; `supervisor` of Farm ALPHA
- **Preconditions:** RLS, two organizations
- **Story flow:**
  1. Copy farm, zone, lot and photo IDs from organization 2.
  2. As manager 1, put them in `#/zones?farm=…`, `#/passport/zone/{id}` and direct API calls.
  3. Mix them: farm 1 in the path, a zone of farm 2 in the body.
  4. As supervisor, repeat with Farm BETA IDs.
- **The story fails if:** Any name, count, photo or record of another tenant is visible, or a write succeeds.
- **Story result (13 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-04-001**<br>Foreign farm in the web address<br>_Refusal_ | Web | `manager` of organization 1 | Open `#/zones?farm=` with a farm ID of organization 2. | No data of that farm is shown. ([wording note](#note-ba-04)) | A name or count of organization 2 is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-002**<br>Foreign zone passport<br>_Refusal_ | Web | `manager` of organization 1 | Open `#/passport/zone/{id}` with a zone of organization 2. | The passport is refused or empty. | The zone is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-003**<br>Foreign farm read<br>_Refusal_ | API | `manager` of organization 1 | `GET /farms/{farmId}/zones` with the foreign farm ID. | The answer is `403`. | Any zone is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-004**<br>Foreign farm write<br>_Refusal_ | API | `manager` of organization 1 | `POST /farms/{farmId}/readings` with the foreign farm ID. | The answer is `403` and no row changes. | A reading is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-005**<br>Foreign lot<br>_Refusal_ | API | `manager` of organization 1 | `GET /farms/{own farm}/lots/{foreign lotId}`. | The lot is refused. | Any lot detail is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-006**<br>Foreign photo<br>_Refusal_ | API | `manager` of organization 1 | `GET /farms/{farmId}/attachments/{id}/content` with a foreign photo ID. | The photo is refused. | The image is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-007**<br>Mixed IDs in one write<br>_Refusal_ | API | `manager` of organization 1 | `POST /farms/{own farm}/readings` with a zone ID of organization 2 in the body. | The write is refused and no row changes. | A reading is stored on either farm. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-008**<br>No hint that an ID exists<br>_Refusal_ | API | `manager` of organization 1 | Compare the answer for a real foreign farm ID with the answer for a random ID. | Both answers are the same. | The answers reveal which ID exists. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-009**<br>Supervisor opens another farm on the web<br>_Refusal_ | Web | `supervisor` of Farm ALPHA | Open `#/zones?farm=` with the Farm BETA ID. | No Farm BETA data is shown. | Any Farm BETA data is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-010**<br>Supervisor reads another farm<br>_Refusal_ | API | `supervisor` of Farm ALPHA | `GET /farms/{BETA}/harvest-reports`. | The answer is `403`. | Any report is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-011**<br>Supervisor writes to another farm<br>_Refusal_ | API | `supervisor` of Farm ALPHA | `POST /farms/{BETA}/readings`. | The answer is `403` and no row changes. | A reading is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-012**<br>Manager opens both own farms<br>_Positive_ | Web | `manager` of organization 1 | Switch between Farm ALPHA and Farm BETA. | Both farms open. ([wording note](#note-ba-04)) | Either farm is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-04-013**<br>Foreign rows at database level<br>_Refusal_ | Database (RLS) | `manager` of organization 1 identity | Select from `zones` for organization 2 as `bumi_api`. | 0 rows are returned. | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-05"></a>

#### BA-05: Two workers share one phone

- **Surface:** Mobile (Real Phone)
- **Roles:** 2 × `field_operator` with their own Shift PIN
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Worker A goes offline and saves one **Daily Field Reading**.
  2. A chooses **Sign Out → Sign out and keep**.
  3. Reconnect. Worker B signs in, opens the sync sheet and taps **Sync now**.
  4. B signs out; A signs in and syncs.
  5. Enter a wrong PIN several times for A.
- **The story fails if:** B sees, edits, sends or deletes A's record, or the reading is stored under B's name.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-05-001**<br>Reading is queued offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` (Worker A) | Airplane Mode on; save one **Daily Field Reading**. | The reading waits in the queue of Worker A. | It is lost or shown as sent. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-002**<br>Sign out and keep<br>_Positive_ | Mobile (Real Phone) | `field_operator` (Worker A) | Choose **Sign Out → Sign out and keep**. | Worker A is signed out and the reading stays on the phone. | The reading is deleted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-003**<br>Worker B sees no foreign item<br>_Refusal_ | Mobile (Real Phone) | `field_operator` (Worker B) | Sign in and open the sync sheet. | The reading of Worker A is not listed. | Worker B sees it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-004**<br>Worker B sends no foreign item<br>_Refusal_ | Mobile (Real Phone) | `field_operator` (Worker B) | Online, tap **Sync now**; check the server. | The reading of Worker A is not on the server. | It is stored, under either name. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-005**<br>Worker A's reading syncs<br>_Positive_ | Mobile (Real Phone) | `field_operator` (Worker A) | Worker B signs out; Worker A signs in and syncs. | The reading is stored under the name of Worker A. | It is missing or under another name. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-006**<br>The reading arrives once<br>_Repeat_ | Web | `supervisor` | Open the zone's readings for that day. | Exactly one reading is shown. | It is missing or appears twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-007**<br>Wrong PIN waits<br>_Refusal_ | Mobile (Real Phone) | `field_operator` (Worker A) | Enter a wrong Shift PIN several times. | A waiting time is imposed and grows. | Unlimited tries are allowed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-008**<br>Too many wrong PINs<br>_Refusal_ | Mobile (Real Phone) | `field_operator` (Worker A) | Keep entering wrong PINs after the waiting times. | The PIN is removed and a full sign-in is needed. | The PIN still works, or the app opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-05-009**<br>Switch crew by PIN<br>_Positive_ | Mobile (Real Phone) | `field_operator` (Workers A and B) | Both workers have signed in on this phone and set a Shift PIN. Go offline, open **Profile**, **Switch person**, choose Worker B and enter their PIN. | Worker B can take over by PIN. | The switch fails, Worker A has to sign out, or Worker B sees Worker A's queued records. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section B — Land, water, irrigation and zero-versus-missing

<a id="ba-06"></a>

#### BA-06: A blank is not a zero

- **Surface:** Web, Mobile
- **Roles:** `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Web: **Zones → Daily input**, type `0` for rain and leave another optional metric blank; save.
  2. Phone: repeat in **Daily Field Reading** for another zone.
  3. Inspect the phone's request body and the stored row.
  4. Try to save with every field blank.
- **The story fails if:** A blank becomes `0`, or a typed `0` becomes `—`.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-06-001**<br>Typed zero on the web<br>_Positive_ | Web | `field_operator` | **Zones → Daily input**: type `0` for rain and save. | Rain is shown as `0`. | Rain shows `—`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-002**<br>Blank on the web<br>_Blank vs zero_ | Web | `field_operator` | In the same form, leave one optional metric blank. | That metric is shown as `—`. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-003**<br>Typed zero on the phone<br>_Positive_ | Mobile | `field_operator` | **Daily Field Reading**, another zone: type `0` for rain and save. | Rain is shown as `0` after sync. | Rain shows `—`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-004**<br>Blank in the phone's request<br>_Blank vs zero_ | Mobile | `field_operator` | Inspect the request body of that reading. | The blank metric is absent from the JSON. | It is sent as `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-005**<br>Zero in the database<br>_Positive_ | Database (RLS) | QA lead | Read the stored row. | Rain is `0`. | Rain is `NULL`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-006**<br>Blank in the database<br>_Blank vs zero_ | Database (RLS) | QA lead | Read the stored row. | The blank metric is `NULL`. | It is `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-007**<br>Blank from the phone shown on the web<br>_Blank vs zero_ | Web | `field_operator` | Open the phone's reading on the web. | The blank metric shows `—`. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-008**<br>Empty web form<br>_Refusal_ | Web | `field_operator` | Save **Daily input** with every field blank. | No reading full of zeros is stored. | Zeros are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-06-009**<br>Empty phone form<br>_Refusal_ | Mobile | `field_operator` | Save **Daily Field Reading** with every field blank. | No reading full of zeros is stored. | Zeros are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-07"></a>

#### BA-07: Explain a water result

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; one complete and one incomplete run
- **Story flow:**
  1. **Zones → Snapshots**, pick a zone and day.
  2. Open **How was this calculated?** or **View trace**.
  3. Compare **Inputs** with the raw daily reading.
  4. Repeat for a day with a missing input.
- **The story fails if:** A value differs from the source, a missing input shows `0`, or a result appears without its inputs.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-07-001**<br>Open the trace<br>_Positive_ | Web | `supervisor` | **Zones → Snapshots**, complete day: open **How was this calculated?** or **View trace**. | The **Calculation trace** opens. | It does not open or is empty. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-002**<br>Inputs match the reading<br>_Positive_ | Web | `supervisor` | Compare **Inputs** with the raw daily reading. | Every value is the same. | A value differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-003**<br>Steps and formulas are shown<br>_Positive_ | Web | `supervisor` | Read the steps of the trace. | Each result has its formula and steps. | A result has no explanation. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-004**<br>Input records are listed<br>_Positive_ | Web | `supervisor` | Read the input records. | They point to the raw rows that were used. | A used record is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-005**<br>Placeholders are marked<br>_Positive_ | Web | `supervisor` | Look at the parameters. | Placeholder parameters are marked. | A placeholder looks approved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-006**<br>Missing input is named<br>_Blank vs zero_ | Web | `supervisor` | Open a day with one missing input. | The text reads "Not calculated — missing: …" with that input. | A result is shown, or the input shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-007**<br>Previous snapshot is kept<br>_Unchangeable_ | Web | `supervisor` | After the incomplete run, look at the accepted snapshot. | The previous accepted snapshot is unchanged. | It is replaced or emptied. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-008**<br>Past runs cannot be changed<br>_Unchangeable_ | Database (RLS) | QA lead | Try `UPDATE` on `calculation_runs`. | The database refuses it. | A row changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-07-009**<br>Past runs cannot be deleted<br>_Unchangeable_ | Database (RLS) | QA lead | Try `DELETE` on `calculation_runs`. | The database refuses it. | A row is removed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-08"></a>

#### BA-08: Decide on suggested irrigation

- **Surface:** Web, Mobile
- **Roles:** `supervisor`; `field_operator` for step 5
- **Preconditions:** RLS, Seed; three zones dry enough to need water
- **Story flow:**
  1. Run the water balance for the three zones.
  2. **Irrigation → Suggested**: **Approve** plan 1.
  3. **Reject** plan 2: try without a reason, then with one.
  4. **Replace** plan 3 with another depth and a reason.
  5. Phone: an operator opens **Plan Irrigation** and submits a plan, then logs **Log Actual Irrigation**.
- **The story fails if:** A reject works without a reason, an operator can approve, a plan is counted as water applied, or any equipment is triggered.
- **Story result (13 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-08-001**<br>Approve a suggestion<br>_Positive_ | Web | `supervisor`; plan 1 | **Irrigation → Suggested**: **Approve**. | The plan becomes **Planned**. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-002**<br>Reject without a reason<br>_Refusal_ | Web | `supervisor`; plan 2 | **Reject** with an empty reason. | The reject is refused. | The plan is rejected. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-003**<br>Reject with a reason<br>_Positive_ | Web | `supervisor`; plan 2 | **Reject** with a reason. | The plan becomes **Rejected** and shows the reason. | The reason is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-004**<br>Replace a plan<br>_Positive_ | Web | `supervisor`; plan 3 | **Replace** with another depth and a reason. | The old plan becomes **Superseded** and links to its replacement. | The link is missing or the old plan is overwritten. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-005**<br>Closed plans stay<br>_Unchangeable_ | Web | `supervisor` | Open **History**. | The rejected and superseded plans are listed. | One is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-006**<br>Operator submits a plan<br>_Positive_ | Mobile | `field_operator` | Submit a plan in **Plan Irrigation**. | The plan waits under **Pending approval**. | It becomes **Planned** at once. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-007**<br>Operator has no approval buttons<br>_Refusal_ | Web | `field_operator` | Open the pending plan. | **Approve**, **Reject** and **Replace** are not offered. | A button is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-008**<br>Operator approves through the API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/irrigation-plans/{planId}/approve`. | The answer is `403`. | The plan is approved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-009**<br>Operator rejects through the API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/irrigation-plans/{planId}/reject`. | The answer is `403`. | The plan is rejected. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-010**<br>Log actual water<br>_Positive_ | Mobile | `field_operator` | Save **Log Actual Irrigation**. | The water is stored as an irrigation event. | The event is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-011**<br>Planned is not applied<br>_Positive_ | Web | `supervisor` | Compare planned and actual water for a zone with a plan but no event. | Actual water does not include the plan. | The plan is counted as water applied. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-012**<br>Same plan sent twice<br>_Repeat_ | API | `field_operator` | Send the same plan twice with one `Idempotency-Key`. | One plan is stored. | Two plans are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-08-013**<br>No machine is started<br>_Refusal_ | Web | `supervisor` | After approval, check the page and device messages. | No command is sent to any equipment. | Any equipment is triggered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-09"></a>

#### BA-09: Keep the water network correct

- **Surface:** Web, API
- **Roles:** `supervisor`; `field_operator` read-only
- **Preconditions:** RLS, Seed; `map` and `water` scopes
- **Story flow:**
  1. **Map → Water network**: follow source → pump → manifold → line → zone.
  2. Add one unconnected node and one unplaced asset; open **Validate**.
  3. Build a loop and validate again.
  4. Retire a line that serves a zone.
  5. Open the same panel as an operator.
- **The story fails if:** A loop or orphan is not reported, a line in use disappears, or history is lost.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-09-001**<br>Follow the network<br>_Positive_ | Web | `supervisor` | **Map → Water network**: follow source → pump → manifold → line → zone. | The path is complete and in order. | A link is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-002**<br>Orphan is reported<br>_Positive_ | Web | `supervisor` | Add one unconnected node; open **Validate**. | The orphan is reported. | It is not reported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-003**<br>Unplaced asset is reported<br>_Positive_ | Web | `supervisor` | Add one asset without a place; open **Validate**. | The unplaced asset is reported. | It is not reported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-004**<br>Disconnected zone is reported<br>_Positive_ | Web | `supervisor` | Leave one zone without a line; open **Validate**. | The disconnected zone is reported. | It is not reported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-005**<br>Loop is reported<br>_Positive_ | Web | `supervisor` | Connect a line back to its start; open **Validate**. | The loop is reported. | It is not reported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-006**<br>Line in use cannot be removed<br>_Refusal_ | Web | `supervisor` | Remove a line that serves a zone. | The answer is `409 IN_USE_RETIRE_INSTEAD`. | The line disappears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-007**<br>Retired line keeps its history<br>_Unchangeable_ | Web | `supervisor` | Retire a line, then open its history. | The earlier data of the line is still there. | History is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-008**<br>Operator can look<br>_Positive_ | Web | `field_operator` | Open **Water network**. | The network is shown. | The panel is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-009**<br>Operator has no edit buttons<br>_Refusal_ | Web | `field_operator` | Look for add, edit and remove buttons. | None is offered. | A button is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-09-010**<br>Operator edits through the API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/water-network/nodes`. | The answer is `403`. | A node is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-10"></a>

#### BA-10: Map, sensors and fire watch

- **Surface:** Web, Mobile
- **Roles:** `field_operator`; `agronomist` for Sensors only
- **Preconditions:** RLS, Seed; one silent sensor
- **Story flow:**
  1. **Map**: show zones, blocks and trackers.
  2. **Sensors**: open a live and a silent sensor.
  3. **Fire watch**: check the **Fire weather index**, hot spots and patrol points.
  4. Phone: record a fire patrol with one smoke stop, offline, then sync.
  5. Leave midday wind empty for one day.
- **The story fails if:** A missing sensor or weather value shows `0`, the index is calculated from missing wind, or a layer breaks the page.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-10-001**<br>Map layers load<br>_Positive_ | Web | `field_operator` | **Map**: show zones, blocks and trackers. | All three layers are drawn with no console error. | A layer is missing or breaks the page. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-002**<br>Live sensor<br>_Positive_ | Web | `field_operator` | **Sensors**: open a live sensor. | The latest value and its time are shown. | The value or the time is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-003**<br>Silent sensor<br>_Blank vs zero_ | Web | `field_operator` | **Sensors**: open a silent sensor. | It reads as stale. | It shows `0` or looks live. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-004**<br>Agronomist opens Sensors<br>_Positive_ | Web | `agronomist`, scope `sensors` | Open **Sensors**. | The sensors are listed. | The page is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-005**<br>Agronomist cannot open Map<br>_Refusal_ | Web | `agronomist` | Type `#/map`. | The page does not open. | The map is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-006**<br>Fire weather index<br>_Positive_ | Web | `field_operator` | **Fire watch**: open a day with full weather. | The **Fire weather index** is shown. | The index is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-007**<br>No wind, no index<br>_Blank vs zero_ | Web | `field_operator` | Open a day with empty midday wind. | The index shows `—` or unavailable. | An index is calculated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-008**<br>No FIRMS key<br>_Blank vs zero_ | Web | `field_operator`; no FIRMS key set | Look at the hot spots. | Hot spots read as unavailable. | They read as "none". | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-009**<br>Patrol stop arrives with its place<br>_Positive_ | Mobile | `field_operator` | Record a patrol with one smoke stop offline; sync; open it on the web. | The stop shows its position. | The position is missing or wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-10-010**<br>Patrol stop arrives once<br>_Repeat_ | Mobile | `field_operator` | Sync again and count the stops. | There is one stop. | The stop is repeated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section C — Crops, oil palm, harvest and fertilizer

<a id="ba-11"></a>

#### BA-11: Spray from stock and keep people out

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `field_operator`
- **Preconditions:** RLS, Seed; one spray item with a good lot, a held lot and an expired lot
- **Story flow:**
  1. **Field setup → Crop treatment**: choose product and stock item, tick **Deduct used quantity from inventory (FEFO)**, enter PHI days and re-entry hours; save.
  2. Check **Inventory → Movement history**.
  3. Repeat choosing the held lot, then the expired lot.
  4. Phone: sync, then scan the zone label.
  5. Try to record a harvest inside the PHI window.
  6. Repeat the spray with re-entry left blank.
- **The story fails if:** A held or expired lot is used, stock moves on a refused save, the warning is missing, or blank re-entry hours count as 0.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-11-001**<br>Spray takes the right lot<br>_Positive_ | Web | `supervisor` | **Field setup → Crop treatment**: choose the item, tick **Deduct used quantity from inventory (FEFO)**, save. | **Inventory → Movement history** shows stock leaving the earliest-expiring good lot. | Another lot is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-002**<br>Re-entry time is set<br>_Positive_ | Web | `supervisor` | In the same spray, enter re-entry hours. | **Re-entry allowed at** is the spray time plus those hours. | The time is missing or wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-003**<br>Held lot<br>_Refusal_ | Web | `supervisor` | Repeat the spray with the held lot. | The save is refused with `409`. | The held lot is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-004**<br>Expired lot<br>_Refusal_ | Web | `supervisor` | Repeat the spray with the expired lot. | The save is refused with `409`. | The expired lot is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-005**<br>A refused spray moves no stock<br>_Refusal_ | Web | `supervisor` | After both refusals, open **Movement history**. | No new movement exists. | Stock was deducted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-006**<br>Keep-out warning on the phone<br>_Positive_ | Mobile | `field_operator` | Sync and scan the zone label. | The zone shows "Do not enter until …". | The warning is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-007**<br>Harvest inside the PHI window, web<br>_Refusal_ | Web | `supervisor` | Record a harvest before the PHI ends. | The harvest is refused (`PHI_HOLD_ACTIVE`). | The harvest is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-008**<br>Harvest inside the PHI window, API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/harvest-reports` for that zone and day. | The harvest is refused (`PHI_HOLD_ACTIVE`). | The harvest is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-009**<br>Blank re-entry hours<br>_Blank vs zero_ | Mobile | `field_operator` | A supervisor saves a spray with re-entry blank; sync and scan the zone. | The zone shows "Recently sprayed, re-entry time not recorded". | The blank counts as 0 hours and no warning appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-11-010**<br>Same spray sent twice<br>_Repeat_ | API | `supervisor` | Send the same treatment twice with one `Idempotency-Key`. | Stock is deducted once. | Stock is deducted twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-12"></a>

#### BA-12: Agronomist field inspection

- **Surface:** Web, API
- **Roles:** `agronomist`
- **Preconditions:** RLS, Seed; scopes `crop`, `water`, `sensors`
- **Story flow:**
  1. **Crops → Observations**: **Record observation**.
  2. **Crops → Scouting & Audit**: **Record pest scouting**.
  3. Add a soil test with `POST /farms/{farmId}/soil-tests`.
  4. Type `#/livestock` and `#/work`, then call the vet-visit and work-order routes.
- **The story fails if:** A permitted write fails, or any vet visit or work order is visible.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-12-001**<br>Record an observation<br>_Positive_ | Web | `agronomist` | **Crops → Observations**: **Record observation**. | It is saved under the agronomist's name. | It is refused or has another name. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-002**<br>Record pest scouting<br>_Positive_ | Web | `agronomist` | **Crops → Scouting & Audit**: **Record pest scouting**. | It is saved under the agronomist's name. | It is refused or has another name. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-003**<br>Add a soil test through the API<br>_Positive_ | API | `agronomist` | `POST /farms/{farmId}/soil-tests` with a zone ID in the body. | It is saved under the agronomist's name. | It is refused or has another name. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-004**<br>Add a soil test on the web<br>_Positive_ | Web | `agronomist` | Open **Crops**, then the **Soil test** tab. | The agronomist can open the form and save. | The form cannot be opened. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-005**<br>Operator adds a soil test<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/soil-tests`. | The answer is `403`. | A soil test is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-006**<br>Livestock page<br>_Refusal_ | Web | `agronomist` | Type `#/livestock`. | The page does not open. | Herd data is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-007**<br>Work page<br>_Refusal_ | Web | `agronomist` | Type `#/work`. | The page does not open. | A work order is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-008**<br>Vet visits API<br>_Refusal_ | API | `agronomist` | `GET /farms/{farmId}/health/vet-visits`. | The answer is `403`. | Any visit is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-009**<br>Work orders API<br>_Refusal_ | API | `agronomist` | `GET /farms/{farmId}/work-orders`. | The answer is `403`. | Any work order is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-010**<br>Vet visits in the database<br>_Refusal_ | Database (RLS) | `agronomist` identity | Select from `vet_visits` as `bumi_api`. | 0 rows are returned. | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-12-011**<br>Work orders in the database<br>_Refusal_ | Database (RLS) | `agronomist` identity | Select from `work_orders` as `bumi_api`. | 0 rows are returned. | Any row is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-13"></a>

#### BA-13: Oil palm from block to mill

- **Surface:** Web, Mobile
- **Roles:** `field_operator` for harvest; `supervisor` for **Harvest check**
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Palm harvest → Harvest log**: **Record harvest (panen)**, leaving loose fruit blank.
  2. Phone: add one **Oil Palm Harvest**, one **Truck load** and one **Weighbridge ticket**.
  3. **Harvest check → Trips**: open the trip, **Add ticket** for a second weighing.
  4. Add grading cuts and a price.
  5. Correct one ticket.
- **The story fails if:** Totals do not match the slips, a missing ticket counts as 0 kg, or a correction overwrites the original.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-13-001**<br>Record a harvest on the web<br>_Positive_ | Web | `field_operator` | **Palm harvest → Harvest log**: **Record harvest (panen)**. | The bunches are listed for the block. | The entry is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-002**<br>Blank loose fruit<br>_Blank vs zero_ | Web | `field_operator` | Leave loose fruit blank in that entry. | Loose fruit shows `—`. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-003**<br>Record a harvest on the phone<br>_Positive_ | Mobile | `field_operator` | Save one **Oil Palm Harvest** and sync. | The entry appears on the web. | It is missing or changed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-004**<br>Record a truck load<br>_Positive_ | Mobile | `field_operator` | Save one **Truck load** and sync. | The load appears in **Harvest check → Trips**. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-005**<br>Record a weighbridge ticket<br>_Positive_ | Mobile | `field_operator` | Save one **Weighbridge ticket** and sync. | The ticket is on its trip. | It is missing or on another trip. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-006**<br>Trip without a ticket<br>_Blank vs zero_ | Web | `supervisor` | **Harvest check → Trips**: open a load without a ticket. | The trip shows **No ticket**. | It counts as 0 kg. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-007**<br>Second weighing<br>_Positive_ | Web | `supervisor` | **Add ticket** to a trip that already has one. | The trip weight is the sum of both. | One weighing is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-008**<br>Payable weight<br>_Positive_ | Web | `supervisor` | Add grading cuts. | Payable weight is net minus cuts. | The figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-009**<br>Correct a ticket<br>_Unchangeable_ | Web | `supervisor` | Correct one ticket and open its history. | The old version is still readable. | The original is overwritten. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-010**<br>Operator opens Harvest check<br>_Refusal_ | Web | `field_operator` | Type `#/harvest`. | The page does not open. | Trips are shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-13-011**<br>Operator corrects a record<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/mill-tickets` with `correctsId` of an existing ticket. | The answer is `403`. | The correction is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-14"></a>

#### BA-14: Homemade fertilizer stays on hold

- **Surface:** Web
- **Roles:** `supervisor` records, packs and sends; `manager` sets and releases holds
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Fertilizer → New batch** with measured and unmeasured feedstock.
  2. **Quality check**: add temperatures.
  3. **Release / hold**: set **Quality hold** (`QA_HOLD`).
  4. Try **Packing**, **Reserve**, **Dispatch sale** and **Send to block**.
  5. Release for internal use, **Send to block**, then hold again.
- **The story fails if:** Held fertilizer leaves the store, a credit is posted twice, or the earlier state is overwritten.
- **Story result (15 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-14-001**<br>Create a batch<br>_Positive_ | Web | `supervisor` | **Fertilizer → New batch** with measured feedstock. | The batch is listed. | The batch is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-002**<br>Unmeasured feedstock<br>_Blank vs zero_ | Web | `supervisor` | Add one feedstock without measured nutrients. | The batch nutrients are marked as estimates. | The estimate looks measured, or the value is 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-003**<br>Operator creates a batch<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/fertilizer/batches`. | The answer is `403`. | A batch is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-004**<br>Quality check<br>_Positive_ | Web | `supervisor` | **Quality check**: add temperatures. | The reading is listed on the batch. | The reading is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-005**<br>Put on hold<br>_Positive_ | Web | `manager` | **Release / hold**: set **Quality hold** (`QA_HOLD`). | The batch shows **Quality hold**. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-006**<br>Supervisor changes the hold<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/fertilizer/batches/{id}/disposition`. | The answer is `403`. | The status changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-007**<br>Pack while on hold<br>_Refusal_ | Web | `supervisor` | **Packing** from the held batch. | The action is refused. | Bags are packed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-008**<br>Reserve while on hold<br>_Refusal_ | Web | `supervisor` | **Reserve** the held batch. | The action is refused. | A reservation is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-009**<br>Sell while on hold<br>_Refusal_ | Web | `supervisor` | **Dispatch sale** from the held batch. | The action is refused. | Fertilizer leaves the store. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-010**<br>Field use while on hold<br>_Refusal_ | Web | `supervisor` | **Send to block** from the held batch. | The action is refused. | A transfer is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-011**<br>Release the batch<br>_Positive_ | Web | `manager` | **Release / hold**: release the batch for internal use. | The batch shows as released for internal use. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-012**<br>Send the released batch<br>_Positive_ | Web | `supervisor` | **Send to block**. | The block receives the nutrient credit. | The credit is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-013**<br>One credit only<br>_Repeat_ | API | `supervisor` | Send the same transfer twice with one `Idempotency-Key`. | One credit is stored. | The credit is posted twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-014**<br>Hold history<br>_Unchangeable_ | Web | `manager` | Hold the batch again and open its history. | Every change is a separate line. | An earlier state is overwritten. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-14-015**<br>Cost is hidden<br>_Refusal_ | Web | `supervisor` | Open the batch. | No cost is shown. | An amount is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section D — Livestock, care cases, parasite cues and Halal isolation

<a id="ba-15"></a>

#### BA-15: Care plan from office to pen

- **Surface:** Web → Mobile (Real Phone)
- **Roles:** `supervisor` opens; `vet` confirms; `field_operator` reads
- **Preconditions:** RLS, Seed; one ear-tagged animal
- **Story flow:**
  1. **Livestock → Herd operations → Sick Animals & Care Plans**: **New care case** with condition, severity, instructions and **Require isolation from herd**.
  2. **Create care work order**.
  3. Phone: sync, go offline, open **Needs Care Today** on My Work.
  4. Scan the ear tag or animal label.
  5. Look for any edit button as the worker; call the care-case write route.
- **The story fails if:** Instructions are shortened or missing, the case is not available offline, or a worker can change it.
- **Story result (14 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-15-001**<br>Open a care case<br>_Positive_ | Web | `supervisor` | **Livestock → Herd operations → Sick Animals & Care Plans**: **New care case** with condition, severity, instructions and **Require isolation from herd**. | The case is listed as open. | The case is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-002**<br>Create the work order<br>_Positive_ | Web | `supervisor` | **Create care work order**. | A work order linked to the case exists. | There is none, or it has no link. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-003**<br>Case reaches the phone<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Sync; open **Needs Care Today** on My Work. | The animal is listed as **Under Care / Sick**. | The animal is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-004**<br>Case is readable offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Airplane Mode on; open the same case. | The case opens. | It is unavailable. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-005**<br>Instructions are complete<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Compare the instructions with the web text. | They are the same, word for word. | Text is shortened or missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-006**<br>Isolation is shown<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Open the case. | **Isolation required** is shown. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-007**<br>Withdrawal date is shown<br>_Positive_ | Mobile (Real Phone) | `field_operator`; animal with a withdrawal date | Open the case. | The withdrawal date is shown. | It is missing or wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-008**<br>Scan opens the animal<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Scan the ear tag or animal label. | The passport of that animal opens with its care status. | Another animal opens, or the status is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-009**<br>Work order opens from the case<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Open the work order from the case. | The linked work order opens. | Another order opens, or none. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-010**<br>Worker has no edit buttons<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Look for create, edit and close buttons on the case. | None is offered. | A button is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-011**<br>Worker creates a case<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/health/care-cases`. | The answer is `403`. | A case is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-012**<br>Worker changes a case<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/health/care-cases/{caseId}/events`. | The answer is `403`. | An event is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-013**<br>Vet opens a case through the API<br>_Positive_ | API | `vet` | `POST /farms/{farmId}/health/care-cases`. | The case is stored under the vet's name. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-15-014**<br>Vet opens a case on the web<br>_Positive_ | Web | `vet` | Look for **New care case**. | The button is offered and works. | The button is hidden. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-16"></a>

#### BA-16: Care history cannot be rewritten

- **Surface:** Web, API
- **Roles:** `supervisor`; `vet` through the API
- **Preconditions:** RLS, Seed; open case from BA-15
- **Story flow:**
  1. **Update status** to **Recovering** with new instructions.
  2. **Update status** to **Cleared** with a note.
  3. Read the case events.
  4. QA lead: try `UPDATE` and `DELETE` on `lvs_care_case_events`.
- **The story fails if:** An earlier instruction is lost, or an event can be edited or deleted.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-16-001**<br>Move to Recovering<br>_Positive_ | Web | `supervisor` | **Update status** to **Recovering** with new instructions. | The case shows **Recovering**. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-002**<br>Move to Cleared<br>_Positive_ | Web | `supervisor` | **Update status** to **Cleared** with a note. | The case shows **Cleared**. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-003**<br>Vet adds an event<br>_Positive_ | API | `vet` | `POST /farms/{farmId}/health/care-cases/{caseId}/events` on an open case. | The event is stored under the vet's name. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-004**<br>Three ordered events<br>_Unchangeable_ | Web | `supervisor` | Read the case events. | Opening, recovering and clearing are listed in order with person and time. | An event, person or time is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-005**<br>First instructions remain<br>_Unchangeable_ | Web | `supervisor` | Read the opening event. | The first instructions are unchanged. | They are replaced. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-006**<br>No update in the database<br>_Unchangeable_ | Database (RLS) | QA lead | Try `UPDATE` on `lvs_care_case_events`. | The database refuses it. | A row changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-007**<br>No delete in the database<br>_Unchangeable_ | Database (RLS) | QA lead | Try `DELETE` on `lvs_care_case_events`. | The database refuses it. | A row is removed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-008**<br>Same event sent twice<br>_Repeat_ | API | `supervisor` | Send the same event twice with one `Idempotency-Key`. | One event is stored. | Two events are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-16-009**<br>Cleared case leaves the phone<br>_Positive_ | Mobile | `field_operator` | Sync and open **Needs Care Today**. | The animal is no longer listed. | It is still listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-17"></a>

#### BA-17: Mother badges

- **Surface:** Web, Mobile
- **Roles:** `supervisor` or `vet` records; `field_operator` reads
- **Preconditions:** RLS, Seed; three cows or does
- **Story flow:**
  1. **Livestock → Herd operations**: record a mating for each.
  2. **Pregnancy check**: save pregnant, not pregnant and unsure, one each.
  3. Record a birth for the pregnant one.
  4. Phone: sync, go offline, open each **Asset Passport**.
- **The story fails if:** A badge is guessed, a missing trait gives a date, or an operator can record a check.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-17-001**<br>Mated badge<br>_Positive_ | Web | `supervisor` | **Livestock → Herd operations**: record a mating. | The mother shows **Mated, not checked**. | The badge is missing, or it says pregnant. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-002**<br>Supervisor records pregnant<br>_Positive_ | Web | `supervisor` | **Pregnancy check**: pregnant. | The badge is **Pregnant**. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-003**<br>Vet records a check<br>_Positive_ | API | `vet` | `POST /farms/{farmId}/livestock/pregnancy-checks`. | The check is stored under the vet's name. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-004**<br>Not pregnant<br>_Positive_ | Web | `supervisor` | **Pregnancy check**: not pregnant for the second animal. | Its expected birth is removed. | An expected birth remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-005**<br>Unsure<br>_Positive_ | Web | `supervisor` | **Pregnancy check**: unsure for the third animal. | **Mated, not checked** stays. | The badge changes to a guess. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-006**<br>Lactating after birth<br>_Positive_ | Web | `supervisor`; profile with a lactation length | Record a birth for the pregnant animal. | The badge becomes **Lactating**. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-007**<br>Missing profile value<br>_Blank vs zero_ | Web | `supervisor`; profile without a lactation length | Open the mother after a birth. | Only the date that needs the value is empty. | A date is invented, or other dates vanish. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-008**<br>Badges offline<br>_Positive_ | Mobile | `field_operator` | Sync, go offline, open each **Asset Passport**. | Each badge is the same as on the web. | A badge is missing or different. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-17-009**<br>Operator records a check<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/livestock/pregnancy-checks`. | The answer is `403`. | A check is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-18"></a>

#### BA-18: Feed more than the store shows

- **Surface:** Web, Mobile
- **Roles:** `field_operator`, `supervisor`
- **Preconditions:** RLS, Seed; feed item with about 20 kg
- **Story flow:**
  1. Phone: **Feed Log** 50 kg from that item.
  2. Check stock and the unsettled feeding on **Livestock**.
  3. Receive 100 kg in **Inventory**; settle the feeding; settle again.
  4. Turn **Inventory** off in **Modules** and log another feeding.
- **The story fails if:** A feeding is lost or refused for lack of stock, stock goes below zero, or feed is counted twice.
- **Story result (8 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-18-001**<br>Feed more than the book shows<br>_Positive_ | Mobile | `field_operator` | **Feed Log** 50 kg from an item with about 20 kg. | The feeding is saved. | It is refused or lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-002**<br>Only real stock is deducted<br>_Positive_ | Web | `supervisor` | Check the stock of the item. | 20 kg was deducted and the stock is not below zero. | Stock is negative or unchanged. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-003**<br>The rest is flagged<br>_Positive_ | Web | `supervisor` | Open the unsettled feeding on **Livestock**. | 30 kg is flagged. | The shortage is hidden. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-004**<br>Settle the feeding<br>_Positive_ | Web | `supervisor` | Receive 100 kg in **Inventory**; settle the feeding. | 30 kg is deducted. | Another quantity is deducted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-005**<br>Settle again<br>_Repeat_ | API | `supervisor` | `POST /farms/{farmId}/livestock/feedings/{eventId}/settle` a second time. | No more stock is deducted. | Stock is deducted twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-006**<br>Intake is unchanged<br>_Positive_ | Web | `supervisor` | Compare feed intake before and after settling. | Intake is 50 kg both times. | Intake changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-007**<br>Operator settles<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/livestock/feedings/{eventId}/settle`. | The answer is `403`. | The feeding is settled. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-18-008**<br>Inventory switched off<br>_Positive_ | Mobile | `field_operator`; `owner` turned **Inventory** off | Log another feeding. | The feeding is saved and marked for follow-up. | It is lost or refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-19"></a>

#### BA-19: No pigs on a Halal farm

- **Surface:** Web, API
- **Roles:** `manager`, `owner`
- **Preconditions:** RLS, Seed; Farm ALPHA has `halal_designated = true`
- **Story flow:**
  1. **Work → Livestock**: create a group with species pig on ALPHA.
  2. Assign the `PIG` profile through the API.
  3. Try a cold-chain carcass lot from a pig source on ALPHA.
  4. On a farm with both flags false, create a pig group.
  5. QA lead: set both flags true with SQL.
- **The story fails if:** Any pig herd, profile, carcass or lot exists on the Halal farm. **This failure stops the release.**
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-19-001**<br>Pig group on the Halal farm<br>_Refusal_ | Web | `manager` | **Work → Livestock**: create a group with species pig on ALPHA. | The save is refused (`HALAL_ESTATE_PORCINE_FORBIDDEN`). | The group is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-002**<br>Pig group through the API<br>_Refusal_ | API | `manager` | `POST /farms/{ALPHA}/animal-groups` with species pig. | The save is refused (`HALAL_ESTATE_PORCINE_FORBIDDEN`). | The group is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-003**<br>Owner has no exception<br>_Refusal_ | API | `owner` | Repeat the same call as owner. | The save is refused (`HALAL_ESTATE_PORCINE_FORBIDDEN`). | The group is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-004**<br>PIG profile<br>_Refusal_ | API | `manager` | `POST /farms/{ALPHA}/livestock/groups/{groupId}/profile` with the `PIG` profile. | The save is refused (`HALAL_ESTATE_PORCINE_FORBIDDEN`). | The profile is assigned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-005**<br>Pig carcass lot<br>_Refusal_ | API | `manager` | `POST /farms/{ALPHA}/cold-chain/lots` from a pig source. | The lot is refused. | The lot is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-006**<br>Farm with both flags false<br>_Refusal_ | API | `manager` | `POST /farms/{farmId}/animal-groups` with species pig on that farm. | The save is refused (`PORCINE_NOT_ALLOWED_ON_FARM`). | The group is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-007**<br>Both flags true<br>_Refusal_ | Database (RLS) | QA lead | Set `halal_designated` and the porcine flag to true with SQL. | A database check refuses it. | Both flags are true. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-008**<br>Nothing is left behind<br>_Refusal_ | Database (RLS) | QA lead | Look for pig herds, lots and stock on ALPHA. | There are none. | Any row exists. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-19-009**<br>No pork price<br>_Refusal_ | Web | `manager` | Open the reference price cards. | Pork is not listed. | Pork is listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-20"></a>

#### BA-20: Parasite reminders are advice only

- **Surface:** Web, Mobile
- **Roles:** `manager` or `vet` sets schedules; `supervisor` defers
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Livestock → Parasite control**: set an interval, a post-paddock-move and a seasonal cue (November to March).
  2. Record a paddock move.
  3. Record three treatments in a row from the same mode-of-action group.
  4. **Acknowledge** one cue and **Defer** another with a reason.
  5. View a herd with no history.
- **The story fails if:** A treatment or stock movement is created, or a herd without history looks overdue.
- **Story result (14 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-20-001**<br>Manager saves an interval cue<br>_Positive_ | Web | `manager` | **Livestock → Parasite control**: set an interval. | The cue is listed. | The cue is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-002**<br>Manager saves a post-move cue<br>_Positive_ | Web | `manager` | Set a post-paddock-move cue; record a paddock move. | The cue appears after the move. | The cue does not appear. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-003**<br>Manager saves a seasonal cue<br>_Positive_ | Web | `manager` | Set a seasonal cue for November to March. | The cue appears in season. | It is missing, or appears out of season. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-004**<br>Vet saves a schedule<br>_Positive_ | API | `vet` | `POST /farms/{farmId}/livestock/parasite-control/schedules`. | The schedule is stored. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-005**<br>Supervisor saves a schedule<br>_Refusal_ | API | `supervisor` | Repeat the same call as supervisor. | The answer is `403`. | The schedule is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-006**<br>Cue status<br>_Positive_ | Web | `supervisor` | Compare each cue with its due date. | The status is **Overdue**, **Due soon** or **On track** as the date requires. | A status is wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-007**<br>Rotation hint<br>_Positive_ | Web | `supervisor` | Record three treatments in a row from one mode-of-action group. | The rotation hint appears after the third. | The hint is missing, or comes early. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-008**<br>Acknowledge<br>_Positive_ | Web | `supervisor` | **Acknowledge** one cue. | The cue shows as acknowledged. | The state does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-009**<br>Defer<br>_Positive_ | Web | `supervisor` | **Defer** another cue with a reason. | The cue moves and shows the reason. | The reason is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-010**<br>Operator defers<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/livestock/parasite-control/cues/defer`. | The answer is `403`. | The cue is deferred. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-011**<br>Advice only<br>_Refusal_ | Web | `supervisor` | After acknowledging, check treatments and **Movement history**. | No treatment and no stock movement was created. | Either was created. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-012**<br>Herd without history<br>_Blank vs zero_ | Web | `supervisor` | Open a herd with no treatments. | It shows **Unscheduled** and `—`. | It looks overdue or shows 0 days. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-013**<br>Alert on the phone<br>_Positive_ | Mobile | `supervisor` | Open **Alerts** on the phone. | **Antiparasitic review due** is listed. | The alert is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-20-014**<br>Parasite card on the phone<br>_Positive_ | Mobile | `supervisor` | Sync, then open **My Work** and look for **Parasite Control Cues**. | The card shows the cues. | A due cue is missing, or a cue shows without the livestock scope. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section E — Aquaculture (opt-in)

<a id="ba-21"></a>

#### BA-21: Pond reading, blank and zero

- **Surface:** Mobile (Real Phone), Web
- **Roles:** `field_operator`; `owner` sets limits
- **Preconditions:** RLS, Seed; aquaculture on; active `CATFISH` cohort on a copied profile with limits
- **Story flow:**
  1. Phone offline: **Aquaculture → Water**, leave **Dissolved oxygen** blank, type `0` for **Ammonia NH3**; save.
  2. Reconnect and sync.
  3. Web: **Aquaculture → Water quality**.
  4. Enter a pH outside the limit, then a good reading.
- **The story fails if:** Oxygen becomes `0`, the reading is duplicated, or the alert is missing or repeated.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-21-001**<br>Blank oxygen<br>_Blank vs zero_ | Mobile (Real Phone) | `field_operator` | Offline, **Aquaculture → Water**: leave **Dissolved oxygen** blank and save; sync. | Oxygen shows `—` on the web. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-002**<br>Typed zero ammonia<br>_Positive_ | Mobile (Real Phone) | `field_operator` | In the same reading, type `0` for **Ammonia NH3**. | Ammonia shows `0` on the web. | It shows `—`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-003**<br>Reading arrives once<br>_Repeat_ | Mobile (Real Phone) | `field_operator` | Sync again and count the readings. | There is one reading. | The reading is duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-004**<br>Limit alert opens<br>_Positive_ | Web | `field_operator` | Enter a pH outside the limit. | One water-limit alert opens. | There is no alert. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-005**<br>Alert is not repeated<br>_Repeat_ | Web | `field_operator` | Enter a second bad pH while the alert is open. | There is still one open alert. | A second alert opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-006**<br>Alert closes<br>_Positive_ | Web | `field_operator` | Enter a good reading. | The alert closes. | The alert stays open. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-007**<br>No limits set<br>_Blank vs zero_ | Web | `field_operator`; cohort without limits | Enter the same bad pH. | The page says that limits are not set and no alert opens. | An alert opens, or the page says the water is fine. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-008**<br>Owner sets limits<br>_Positive_ | API | `owner` | `POST /farms/{farmId}/aquaculture/aqua-profiles/{profileId}/versions`. | A new version is stored. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-21-009**<br>Manager sets limits<br>_Refusal_ | API | `manager` | Repeat the same call as manager. | The answer is `403`. | A version is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-22"></a>

#### BA-22: Species decide which actions exist

- **Surface:** Mobile, Web
- **Roles:** `field_operator`
- **Preconditions:** RLS; active cohorts of `GREEN_MUSSEL`, `COTTONII` and `CATFISH`
- **Story flow:**
  1. Phone: open **Event type** for each cohort.
  2. Save a treatment on catfish with 7 withdrawal days.
  3. Open the harvest event.
  4. Call the feeding route for the mussel cohort.
- **The story fails if:** A wrong action is offered or accepted, or a harvest is saved during withdrawal.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-22-001**<br>No feeding for mussel<br>_Refusal_ | Mobile | `field_operator`; `GREEN_MUSSEL` | Open **Event type**. | **Feeding** is not offered. | It is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-002**<br>No feeding for seaweed<br>_Refusal_ | Mobile | `field_operator`; `COTTONII` | Open **Event type**. | **Feeding** is not offered. | It is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-003**<br>Feeding for catfish<br>_Positive_ | Mobile | `field_operator`; `CATFISH` | Open **Event type**. | **Feeding** is offered. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-004**<br>Drying yield for seaweed<br>_Positive_ | Mobile | `field_operator`; `COTTONII` | Open **Event type**. | **Drying yield** is offered. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-005**<br>No drying yield for catfish<br>_Refusal_ | Mobile | `field_operator`; `CATFISH` | Open **Event type**. | **Drying yield** is not offered. | It is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-006**<br>No drying yield for mussel<br>_Refusal_ | Mobile | `field_operator`; `GREEN_MUSSEL` | Open **Event type**. | **Drying yield** is not offered. | It is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-007**<br>Mussel feeding through the API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/aquaculture/cohorts/{cohortId}/events` with a feeding. | The event is refused. | The feeding is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-008**<br>Harvest during withdrawal, phone<br>_Refusal_ | Mobile | `field_operator` | Save a catfish treatment with 7 withdrawal days; open the harvest event. | It is blocked with "Withdrawal active until {date}". | The harvest can be saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-009**<br>Harvest during withdrawal, web<br>_Refusal_ | Web | `field_operator` | Try the same harvest on the web. | The harvest is refused. | The harvest is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-22-010**<br>Harvest during withdrawal, API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/aquaculture/cohorts/{cohortId}/events` with a harvest. | The harvest is refused. | The harvest is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-23"></a>

#### BA-23: A late treatment record holds past harvests

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; aquaculture and commerce on
- **Story flow:**
  1. Record a partial harvest of 100 kg with grades adding to 110 kg.
  2. Save again with grades adding to 100 kg; note the `AQU-` lot.
  3. Record a treatment dated before the harvest whose withdrawal covers it.
  4. Open **Production lots** and **Compliance**; try to sell the lot.
  5. Dispatch a different clean lot, then correct its harvest.
- **The story fails if:** The held lot can be sold, the late treatment is refused or lost, or a dispatched lot changes. **This failure stops the release.**
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-23-001**<br>Grades above the harvest<br>_Refusal_ | Web | `supervisor` | Record a partial harvest of 100 kg with grades adding to 110 kg. | The save is refused. | The harvest is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-002**<br>Grades equal to the harvest<br>_Positive_ | Web | `supervisor` | Save with grades adding to 100 kg. | An `AQU-` lot is created. | There is no lot. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-003**<br>Late treatment is accepted<br>_Positive_ | Web | `supervisor` | Record a treatment dated before the harvest whose withdrawal covers it. | The treatment is saved. | It is refused or lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-004**<br>Past harvest is held<br>_Positive_ | Web | `supervisor` | Open the lot in **Production lots**. | The lot is quarantined with `RETRO_WITHDRAWAL_HOLD`. | The lot is still active. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-005**<br>Hold is on Compliance<br>_Positive_ | Web | `supervisor` | Open **Compliance**. | The held lot is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-006**<br>Linked stock is blocked<br>_Refusal_ | Web | `supervisor` | Issue stock linked to the held lot. | The issue is refused. | Stock leaves the store. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-007**<br>Held lot cannot be sold<br>_Refusal_ | Web | `supervisor` | **Commerce → Dispatch lot** with the held lot. | The dispatch is refused. | The lot ships. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-008**<br>Held lot through the API<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/commerce/dispatches` with the held lot. | The dispatch is refused. | The lot ships. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-009**<br>Supervisor releases the lot<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/lots/{lotId}/release`. | The answer is `403`. | The lot is released. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-23-010**<br>Dispatched harvest cannot be corrected<br>_Unchangeable_ | Web | `supervisor`; a clean lot already dispatched | Correct the harvest of that lot. | The answer is `409 LOT_IN_USE`. ([wording note](#note-ba-23)) | The dispatched lot changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section F — Field work, offline queue, hardware and losses

<a id="ba-24"></a>

#### BA-24: A full shift without signal

- **Surface:** Mobile (Real Phone), Web
- **Roles:** `field_operator`
- **Preconditions:** RLS, Seed; synced once
- **Story flow:**
  1. Turn on Airplane Mode; on USB also run `adb reverse --remove-all`.
  2. Save a **Daily Field Reading**, a **Feed Log** and a **Report Issue**.
  3. Close and reopen the app; unlock with the PIN.
  4. Reconnect. Switch the network off and on during the sync.
  5. Open **Sent today** and the web.
- **The story fails if:** A record is lost, duplicated, or given the sync time as the observation time.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-24-001**<br>Save a reading offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Airplane Mode on (on USB also `adb reverse --remove-all`); save a **Daily Field Reading**. | The reading is queued. | It is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-002**<br>Save a feeding offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Save a **Feed Log**. | The feeding is queued. | It is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-003**<br>Save a report offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Save a **Report Issue**. | The report is queued. | It is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-004**<br>Queue count<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Read the pill. | It shows "Offline · 3 queued". | The count is wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-005**<br>Queue survives a restart<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Close and reopen the app; unlock with the PIN. | The pill still shows 3 queued. | An item is gone. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-006**<br>Everything is sent<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Reconnect, switching the network off and on during the sync; open **Sent today**. | All three records are listed. | A record is missing or stuck. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-007**<br>Reading arrives once<br>_Repeat_ | Web | `supervisor` | Count that reading on the web. | There is one row. | It is missing or duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-008**<br>Feeding arrives once<br>_Repeat_ | Web | `supervisor` | Count that feeding on the web. | There is one row. | It is missing or duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-009**<br>Report arrives once<br>_Repeat_ | Web | `supervisor` | Count that report on the web. | There is one row. | It is missing or duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-24-010**<br>Original time is kept<br>_Positive_ | Web | `supervisor` | Compare each observation time with the time it was saved. | The times match. | The sync time is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-25"></a>

#### BA-25: A refused record stays visible

- **Surface:** Mobile (Real Phone)
- **Roles:** `field_operator`, `supervisor`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Phone offline: save a **Harvest Report** for zone X.
  2. Web: record a spray on zone X with a PHI covering that day.
  3. Reconnect and wait at least 5 minutes.
  4. Repeat with a **Birth / Death** entry for more head than the herd has.
  5. Use **Edit & resend** on one and **Discard** on the other.
- **The story fails if:** A record disappears without the worker's choice, or it is retried forever.
- **Story result (7 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-25-001**<br>Refused harvest stays<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Offline, save a **Harvest Report** for zone X; the office records a spray with a PHI covering that day; reconnect. | The harvest is under **Conflicts & Needs Review**. ([wording note](#note-ba-25)) | It disappears, or is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-002**<br>Refused death stays<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Offline, save a **Birth / Death** entry for more head than the herd has; reconnect. | The entry is under **Conflicts & Needs Review**. ([wording note](#note-ba-25)) | It disappears, or is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-003**<br>Conflict count<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Read the pill. | It shows the number of conflicts. | The count is missing or wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-004**<br>Readable reason<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Open each conflict. | The reason is in plain words. | Only a code is shown, or nothing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-005**<br>No endless retry<br>_Repeat_ | Mobile (Real Phone) | `field_operator` | Wait at least 5 minutes and watch the requests. | The refused records are not sent again. | They are resent every two minutes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-006**<br>Edit and resend<br>_Positive_ | Mobile (Real Phone) | `field_operator` | **Edit & resend** the death with a correct number. | The corrected entry is stored once. | It is stored twice or refused again. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-25-007**<br>Discard<br>_Positive_ | Mobile (Real Phone) | `field_operator` | **Discard** the harvest and confirm. | The harvest leaves the list. | It comes back, or is sent. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-26"></a>

#### BA-26: Photo, location and tags

- **Surface:** Mobile (Real Phone)
- **Roles:** `field_operator`; `supervisor` writes NFC
- **Preconditions:** RLS, Seed; printed labels and a blank NFC tag
- **Story flow:**
  1. Take a photo in **Birth / Death** and on a work order.
  2. Add a fire stop outdoors and compare the position with the site.
  3. Offline, scan a zone QR `bumi://v1/zone/{id}`.
  4. Write and then read an NFC tag as supervisor.
  5. Scan a damaged label and one from another farm.
  6. Open a photo address without signing in.
- **The story fails if:** A wrong asset opens, a photo is public or lost, or an operator can write tags.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-26-001**<br>Photo on a death<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Take a photo in **Birth / Death**; sync; open it on the web. | The photo opens. | The photo is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-002**<br>Photo on a work order<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Add a photo to a work order; sync; open it on the web. | The photo opens. | The photo is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-003**<br>Position<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Add a fire stop outdoors; compare it with the site on the map. | The position is within the shown accuracy. | The position is wrong or missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-004**<br>Zone QR offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Airplane Mode on; scan `bumi://v1/zone/{id}`. | The right **Asset Passport** opens with an offline notice. | Another asset opens, or there is no notice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-005**<br>Write an NFC tag<br>_Positive_ | Mobile (Real Phone) | `supervisor` | Write a blank tag for an asset. | The tag is written. | The write fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-006**<br>Read an NFC tag<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Tap the written tag. | The right **Asset Passport** opens. | Another asset opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-011**<br>Device QR/NFC commissioning & foreign-farm refusal<br>_Positive / Refusal_ | Mobile | `field_operator` | Scan `bumi://v1/device/{id}` for a live unreceived device, a `simulated` device, and a foreign-farm device ID. | Unreceived shows **Waiting for first packet** and `—`; `simulated` shows **Simulated packet only** and never counts as hardware-verified; foreign-farm device is refused without leaking data. | Missing shows `0`, simulated counts as verified, or foreign device opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-007**<br>Operator writes a tag<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Look for the NFC write action. | It is not offered. | The operator can write a tag. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-008**<br>Damaged label<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Scan a damaged label. | A clear message appears and nothing opens. | The app crashes, or another asset opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-009**<br>Foreign label<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Scan a label of another farm. | A clear message appears and nothing opens. | The foreign asset opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-26-010**<br>Photo without sign-in<br>_Refusal_ | API | Nobody signed in | Open the photo address. | The photo is refused. | The image is public. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-27"></a>

#### BA-27: Costly loss and alert follow-up

- **Surface:** Mobile → Web
- **Roles:** `field_operator` → `supervisor`; `manager` sets the rule
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Settings**: switch on a cattle death rule with a limit of 1.
  2. Phone: record the death in **Birth / Death** with a photo.
  3. Web: **Loss sign-off**, approve one; reject another without, then with, a note.
  4. **Alerts**, any open alert: **Acknowledge**, then **Resolve** without, then with, a reason; open **History**.
  5. View the same alert on the phone as operator.
- **The story fails if:** A loss is decided twice, history is changed, an empty note is accepted, or an operator can decide.
- **Story result (16 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-27-001**<br>Loss rule<br>_Positive_ | Web | `manager` | **Settings**: switch on a cattle death rule with a limit of 1. | The rule is stored. | The rule is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-002**<br>Death waits for sign-off<br>_Positive_ | Mobile | `field_operator` | Record a death in **Birth / Death** with a photo; sync. | **Loss sign-off** shows it as **Not final**. | It is final without a decision. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-003**<br>Evidence is visible<br>_Positive_ | Web | `supervisor` | Open the loss in **Loss sign-off**. | The worker's photo is shown. | The photo is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-004**<br>Approve a loss<br>_Positive_ | Web | `supervisor` | Approve one loss. | The loss becomes final. | The state does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-005**<br>Reject without a note<br>_Refusal_ | Web | `supervisor` | Reject another loss with an empty note. | The reject is refused. | The loss is rejected. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-006**<br>Reject with a note<br>_Positive_ | Web | `supervisor` | Reject it with a note. | The head count is restored by a new entry. | The count is wrong, or the old entry is edited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-007**<br>Decide twice<br>_Unchangeable_ | API | `supervisor` | `POST /farms/{farmId}/loss-reviews/{id}/decision` on a decided loss. | The second decision is refused. | The decision changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-008**<br>Operator decides a loss<br>_Refusal_ | API | `field_operator` | The same call as operator on an open loss. | The answer is `403`. | The loss is decided. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-009**<br>Acknowledge an alert<br>_Positive_ | Web | `supervisor` | **Alerts**: **Acknowledge** an open alert. | It moves `OPEN` → `ACKNOWLEDGED`. | The state does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-010**<br>Resolve without a reason<br>_Refusal_ | Web | `supervisor` | **Resolve** with an empty reason. | The resolve is refused. | The alert is resolved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-011**<br>Resolve with a reason<br>_Positive_ | Web | `supervisor` | **Resolve** with a reason. | It moves `ACKNOWLEDGED` → `RESOLVED`. | The state does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-012**<br>Alert history<br>_Unchangeable_ | Web | `supervisor` | Open **History**. | Each step shows person, time and reason. | A step is missing or changed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-013**<br>Operator has no alert buttons, web<br>_Refusal_ | Web | `field_operator` | Open an open alert. | **Acknowledge** and **Resolve** are not offered. | A button is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-014**<br>Operator has no alert buttons, phone<br>_Refusal_ | Mobile | `field_operator` | Open the same alert on the phone. | **Acknowledge** and **Resolve** are not offered. | A button is offered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-015**<br>Operator resolves through the API<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/alerts/{id}/resolve`. | The answer is `403`. | The alert is resolved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-27-016**<br>Supervisor acts offline<br>_Refusal_ | Mobile | `supervisor` | Airplane Mode on; try **Acknowledge**. | The phone says that a connection is needed. | The action seems done but is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section G — Inventory, post-production, commerce and finance

<a id="ba-28"></a>

#### BA-28: Right lot out, honest count

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `field_operator`
- **Preconditions:** RLS, Seed; one item with three lots
- **Story flow:**
  1. **Inventory → Receive** lots with early, late and past expiry.
  2. **Hold lot** on the early one with a reason.
  3. **Issue** a quantity.
  4. Phone: **Count stock**, leaving one shelf empty and typing `0` for another.
  5. Web: **Stock counts**, review and post.
  6. Send the same issue twice with one `Idempotency-Key`.
- **The story fails if:** A held or expired lot is issued, stock goes negative, an old movement changes, or an empty shelf becomes zero.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-28-001**<br>Receive lots<br>_Positive_ | Web | `supervisor` | **Inventory → Receive** lots with early, late and past expiry. | Three lots are listed with their dates. | A lot or date is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-002**<br>Hold a lot<br>_Positive_ | Web | `supervisor` | **Hold lot** on the early one with a reason. | The lot is on hold with the reason. | The reason is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-003**<br>Operator holds a lot<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/inventory/lots/{lotId}/hold`. | The answer is `403`. | The lot is held. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-004**<br>Issue skips the held lot<br>_Refusal_ | Web | `supervisor` | **Issue** a quantity. | Nothing leaves the held lot. | The held lot is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-005**<br>Issue skips the expired lot<br>_Refusal_ | Web | `supervisor` | Look at the same issue. | Nothing leaves the expired lot. | The expired lot is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-006**<br>Issue more than available<br>_Refusal_ | Web | `supervisor` | **Issue** more than the good lot holds. | The issue is refused and stock is unchanged. | Stock goes negative. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-007**<br>Same issue sent twice<br>_Repeat_ | API | `supervisor` | Send the same issue twice with one `Idempotency-Key`. | One movement is stored. | Two movements are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-008**<br>Blind count<br>_Refusal_ | Mobile | `field_operator` | **Count stock**: look for the book quantity. | It is not shown. | The book quantity is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-009**<br>Empty shelf<br>_Blank vs zero_ | Mobile | `field_operator` | Leave one shelf empty and submit. | The shelf stays uncounted. | It is counted as 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-010**<br>Typed zero<br>_Positive_ | Mobile | `field_operator` | Type `0` for another shelf and submit. | The shelf is counted as 0. | It stays uncounted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-011**<br>Post the count<br>_Positive_ | Web | `supervisor` | **Stock counts**: review and post. | The difference is a new movement. | An old movement is edited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-28-012**<br>Operator posts a count<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/inventory/counts/{countId}/post`. | The answer is `403`. | The count is posted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-29"></a>

#### BA-29: Trace a lot and its losses

- **Surface:** Web
- **Roles:** `supervisor`; `manager` adds the storage unit
- **Preconditions:** RLS, Seed; post-production on
- **Story flow:**
  1. **Post-prod → Storage & grading**: add a unit, deposit a 100 kg lot, grade it into 60 + 30 kg with 10 kg rejected.
  2. Try outputs of 120 kg.
  3. **Processing**: run one grade with a loss.
  4. **Quality & CoA**: record a failed test.
  5. **Recall trace** from the origin; open **Production lots**.
- **The story fails if:** A link is missing, weight appears or vanishes, or the recall misses a dispatched lot.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-29-001**<br>Add a storage unit<br>_Positive_ | Web | `manager` | **Post-prod → Storage & grading**: add a unit. | The unit is listed. | The unit is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-002**<br>Supervisor adds a unit<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/post-production/storage-units`. | The answer is `403`. | The unit is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-003**<br>Deposit a lot<br>_Positive_ | Web | `supervisor` | Deposit a 100 kg lot. | The unit holds 100 kg of that lot. | The weight or the lot is wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-004**<br>More out than in<br>_Refusal_ | Web | `supervisor` | Grade the lot into outputs of 120 kg. | The save is refused. | The run is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-005**<br>Grade a lot<br>_Positive_ | Web | `supervisor` | Grade it into 60 + 30 kg with 10 kg rejected. | The outputs link to the source lot. | A link is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-006**<br>Processing loss<br>_Positive_ | Web | `supervisor` | **Processing**: run one grade with a loss. | Kilograms in equal kilograms out plus loss. | Weight appears or vanishes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-007**<br>Operator grades<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/post-production/grading-runs`. | The answer is `403`. | The run is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-008**<br>Failed quality test<br>_Positive_ | Web | `supervisor` | **Quality & CoA**: record a failed test. | The failed result is shown on the lot. | The result is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-009**<br>Recall<br>_Positive_ | Web | `supervisor` | **Recall trace** from the origin lot. | Origin, outputs, storage and buyers are listed. | A dispatched lot is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-29-010**<br>Runs cannot be changed<br>_Unchangeable_ | Database (RLS) | QA lead | Try `UPDATE` on `pp_grading_runs`. | The database refuses it. | A row changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-30"></a>

#### BA-30: Sell, and settle with partners

- **Surface:** Web
- **Roles:** `manager`; `field_operator` with `commerce` scope
- **Preconditions:** RLS, Seed; commerce on
- **Story flow:**
  1. **Commerce**: **Add quote** below break-even, **Create order**, **Record ticket**, **Dispatch lot**, **Create invoice**.
  2. Try to dispatch a lot marked **HELD**.
  3. **Accounting Export**: **Create export batch** twice.
  4. **Partnerships**: add an advance without a price.
  5. Read the same pages and API answers as operator.
- **The story fails if:** The net shows `0` or a partial sum, money is visible below manager, a held lot ships, or any payment is started.
- **Story result (16 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-30-001**<br>Quote below break-even<br>_Positive_ | Web | `manager` | **Commerce**: **Add quote** below break-even. | The quote is saved with a warning. | There is no warning, or the save is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-002**<br>Create an order<br>_Positive_ | Web | `manager` | **Create order** from the quote. | The order is listed. | The order is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-003**<br>Record a ticket<br>_Positive_ | Web | `supervisor` | **Record ticket** for the order. | The ticket is listed. | The ticket is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-004**<br>Dispatch a good lot<br>_Positive_ | Web | `supervisor` | **Dispatch lot** with an active lot. | The dispatch is listed. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-005**<br>Dispatch a held lot<br>_Refusal_ | Web | `supervisor` | Choose a lot marked **HELD**. | The dispatch is refused. | The held lot ships. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-006**<br>Create an invoice<br>_Positive_ | Web | `manager` | **Create invoice**. | The invoice is listed and no payment is started. | The invoice is missing, or a payment is started. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-007**<br>Export once<br>_Repeat_ | Web | `manager` | **Accounting Export**: **Create export batch** twice. | The invoice is only in the first batch. | It is exported twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-008**<br>Advance without a price<br>_Blank vs zero_ | Web | `manager` | **Partnerships**: add an advance without a price. | The partner's net amount shows `—`. | It shows `0` or a partial sum. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-009**<br>Unpriced item is counted<br>_Positive_ | Web | `manager` | Open the same partner. | One unpriced item is reported. | The item is not mentioned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-010**<br>Net amount in the API<br>_Blank vs zero_ | API | `manager` | `GET /farms/{farmId}/commerce/partnerships/summary`. | `netPartnerEntitlementIdr` is `null`. | It is a number. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-011**<br>Operator sees no sales money<br>_Refusal_ | API | `field_operator`, scope `commerce` | `GET /farms/{farmId}/commerce/summary`. | Every `*_idr` value is hidden. | An amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-012**<br>Operator sees no partner money<br>_Refusal_ | API | `field_operator`, scope `commerce` | `GET /farms/{farmId}/commerce/partnerships/summary`. | Every `*_idr` value is hidden. | An amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-013**<br>Operator reads sales orders<br>_Positive_ | API | `field_operator`, scope `commerce` | `GET /farms/{farmId}/commerce/orders` with one sales and one purchase order. | Only the sales order is returned, and every `*_idr` value is `null`. | A purchase order or an amount is returned, or the answer is `403`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-014**<br>Operator reads invoices<br>_Refusal_ | API | `field_operator`, scope `commerce` | `GET /farms/{farmId}/commerce/invoices`. | The answer is `403`. | Any invoice is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-015**<br>Supervisor reads invoices<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/commerce/invoices`. | The answer is `403`. | Any invoice is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-016**<br>Operator page shows no money<br>_Refusal_ | Web | `field_operator`, scope `commerce` | Open **Commerce**. | No amount is visible. | An amount is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-30-017**<br>Operator cannot create an order<br>_Refusal_ | API | `field_operator`, scope `commerce` | `POST /farms/{farmId}/commerce/orders`. | The answer is `403`. | The order is created. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-31"></a>

#### BA-31: Government reference prices

- **Surface:** Web
- **Roles:** `manager`; `field_operator` reads where allowed
- **Preconditions:** RLS, Seed; `BUMI_MARKET_PRICES_SYNC_ENABLED=true` for live prices
- **Story flow:**
  1. **Field setup**, location: choose a province, **Save province**.
  2. View the price card in **Finance → Batch costing**, **Commerce → Contacts & Contracts**, **Harvest check** and **Aquaculture**.
  3. Choose a province without data, then clear the province.
  4. Compare stored costs and quotes before and after.
- **The story fails if:** A fallback is not labelled, a missing price shows `0`, or history is recalculated. If the feed is off or has never run, mark the price match BLOCKED and test only the `—` case.
- **Story result (13 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-31-001**<br>Choose a province<br>_Positive_ | Web | `manager` | **Field setup**, location: choose a province; **Save province**. | The province is stored. | The choice is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-002**<br>Operator changes the location<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/location`. | The answer is `403`. | The location changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-003**<br>Card in Batch costing<br>_Positive_ | Web | `manager`; live feed | **Finance → Batch costing**: open the price card. | Price, agency, region and date are shown. | One of the four is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-004**<br>Card in Contacts & Contracts<br>_Positive_ | Web | `manager`; live feed | **Commerce → Contacts & Contracts**: open the price card. | Price, agency, region and date are shown. | One of the four is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-005**<br>Card in Harvest check<br>_Positive_ | Web | `manager`; live feed | **Harvest check**: open the price card. | The card is shown with its source. | The card is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-006**<br>Card in Aquaculture<br>_Positive_ | Web | `manager`; live feed | **Aquaculture**: open the price card. | The card is shown with its source. | The card is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-007**<br>Operator reads a card<br>_Positive_ | Web | `field_operator` | **Aquaculture**: open the price card. | The public price is readable. | The card is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-008**<br>National fallback<br>_Positive_ | Web | `manager`; live feed | Choose a province without data. | The price is labelled **National (HNT)**. | The fallback is not labelled. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-009**<br>Province cleared<br>_Positive_ | Web | `manager`; live feed | Clear the province. | The price is labelled **National (HNT)**. | A provincial price stays. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-010**<br>No catfish price<br>_Blank vs zero_ | Web | `manager` | Open the catfish card. | It shows `—`. | It shows `0` or another fish. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-011**<br>No oil palm fruit price<br>_Blank vs zero_ | Web | `manager` | Open the oil palm fruit card. | It shows `—`. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-012**<br>Old price warning<br>_Positive_ | Web | `manager`; an old stored price | Open its card. | A warning about the age is shown. | The price looks current. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-31-013**<br>Stored figures do not move<br>_Unchangeable_ | Web | `manager` | Compare a stored cost, quote and ticket before and after the price changes. | All three are unchanged. | History is recalculated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section H — Modules, audit log and bilingual parity

<a id="ba-32"></a>

#### BA-32: Switch a module off

- **Surface:** Web, Mobile, API
- **Roles:** `owner` → `field_operator`
- **Preconditions:** RLS, Seed; aquaculture on with data
- **Story flow:**
  1. Phone: queue one pond reading offline.
  2. Web: **Modules**, **Disable** Aquaculture.
  3. Refresh the web; open `#/aquaculture`; call its API.
  4. Phone: reconnect and sync; check My Work and All Tools.
  5. Enable it again. Repeat with Livestock.
- **The story fails if:** A page crashes, the API still answers, data is deleted, or the queued reading vanishes.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-32-001**<br>Owner switches a module off<br>_Positive_ | Web | `owner` | **Modules**: **Disable** Aquaculture. | The module shows as off. | The state does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-002**<br>Manager switches a module<br>_Refusal_ | API | `manager` | `PUT /organizations/{organizationId}/modules/{moduleKey}`. | The answer is `403`. | The module changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-003**<br>Menu entry disappears<br>_Refusal_ | Web | `field_operator` | Refresh the web. | Aquaculture is not in the menu. | It is still listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-004**<br>Typed address<br>_Refusal_ | Web | `field_operator` | Open `#/aquaculture`. | The page does not open and nothing crashes. | Data is shown, or the page is blank. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-005**<br>API is closed<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/aquaculture/cohorts`. | The answer is `403`. | Data is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-006**<br>Queued reading is kept<br>_Positive_ | Mobile (Real Phone) | `field_operator`; one pond reading queued offline before the switch | Reconnect and sync. | The reading is kept with an explanation. | It vanishes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-007**<br>Phone tools disappear<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Open My Work and All Tools after the sync. | Aquaculture cards and tools are gone. | One is still shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-008**<br>Data returns<br>_Positive_ | Web | `owner` | Enable Aquaculture again. | All old data is back. | Data is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-009**<br>Livestock off<br>_Refusal_ | Web | `field_operator`; `owner` turned Livestock off | Refresh and open `#/livestock`. | The page does not open and nothing crashes. | Data is shown, or the page is blank. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-32-010**<br>Livestock back on<br>_Positive_ | Web | `owner` | Enable Livestock again. | All old herd data is back. | Data is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-33"></a>

#### BA-33: Audit log is complete

- **Surface:** Web
- **Roles:** `manager`, `owner`
- **Preconditions:** RLS; sections A–G already run
- **Story flow:**
  1. Open **Audit log** (`#/auditlog`).
  2. Filter by each record type.
  3. Find the entries made in BA-14, BA-27 and BA-28.
  4. Look for the calculation run, irrigation approval and module change from BA-07, BA-08 and BA-32.
  5. **Export CSV**; check the **Outbox events** tab.
- **The story fails if:** An entry is missing for a listed type, or can be edited.
- **Story result (19 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-33-001**<br>Manager opens the log<br>_Positive_ | Web | `manager` | Open **Audit log** (`#/auditlog`). | Entries are listed in time order. | The page is refused or out of order. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-002**<br>Owner opens the log<br>_Positive_ | Web | `owner` | Open **Audit log** (`#/auditlog`). | Entries are listed in time order. | The page is refused or out of order. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-003**<br>Supervisor is refused<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-004**<br>Operator is refused<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-005**<br>Vet is refused<br>_Refusal_ | API | `vet` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-006**<br>Agronomist is refused<br>_Refusal_ | API | `agronomist` | `GET /farms/{farmId}/audit-log`. | The answer is `403`. | Any entry is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-007**<br>Alert changes<br>_Positive_ | Web | `manager` | Filter and find the alert from BA-27. | Each step has person, time and reason. | A step or field is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-008**<br>Fertilizer release<br>_Positive_ | Web | `manager` | Filter and find the batch from BA-14. | The change shows old and new values. | The entry or a value is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-009**<br>Stock movements<br>_Positive_ | Web | `manager` | Filter and find the issue from BA-28. | The movement has person, time and quantity. | The entry or a field is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-010**<br>Lot holds<br>_Positive_ | Web | `manager` | Filter and find the hold from BA-28. | The hold has person, time and reason. | The entry or a field is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-011**<br>Pond profile changes<br>_Positive_ | Web | `manager`; a cohort moved to another profile version | Filter and find the change. | The change shows old and new values. | The entry or a value is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-012**<br>Loss decisions<br>_Positive_ | Web | `manager` | Filter and find the decision from BA-27. | The decision has person, time and note. | The entry or a field is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-013**<br>Calculation runs<br>_Positive_ | Web | `manager` | Look for the run from BA-07. | The run is listed. | The run is not listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-014**<br>Irrigation approvals<br>_Positive_ | Web | `manager` | Look for the approval from BA-08. | The approval is listed. | The approval is not listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-015**<br>Module changes<br>_Positive_ | Web | `manager` | Look for the switch from BA-32. | The change is listed. | The change is not listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-016**<br>Team changes<br>_Positive_ | Web | `manager` | Look for the assignment from BA-02. | The change is listed. | The change is not listed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-017**<br>Log is read-only<br>_Unchangeable_ | Web | `manager` | Look for edit and delete actions on an entry. | There are none. | An entry can be edited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-018**<br>Export<br>_Positive_ | Web | `manager` | **Export CSV**. | The file holds the filtered entries. | Entries are missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-33-019**<br>Outbox<br>_Positive_ | Web | `manager` | Open the **Outbox events** tab. | The events are listed with their state. | The tab is empty or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-34"></a>

#### BA-34: English and Indonesian match

- **Surface:** Web, Mobile
- **Roles:** All roles
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Switch language on the web and in the phone menu.
  2. Repeat one save, one validation error, one refusal and one alert in each language.
  3. Switch light and dark theme.
  4. Go offline on the web and switch language.
- **The story fails if:** Any key name, untranslated text or raw code such as `pending_approval` appears, or text is cut off.
- **Story result (13 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-34-001**<br>Web labels<br>_Positive_ | Web | `manager` | Switch to Indonesian and open every view. | Every label is translated. | A key name or English text appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-002**<br>Phone labels<br>_Positive_ | Mobile | `field_operator` | Switch to Indonesian in the phone menu and open every screen. | Every label is translated. | A key name or English text appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-003**<br>Save message, web<br>_Positive_ | Web | `supervisor` | Save one record in each language. | The message is in the chosen language. | It is untranslated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-004**<br>Save message, phone<br>_Positive_ | Mobile | `field_operator` | Save one record in each language. | The message is in the chosen language. | It is untranslated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-005**<br>Validation error, web<br>_Positive_ | Web | `supervisor` | Cause one error in each language. | The message is in the chosen language. | A raw code or wrong language appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-006**<br>Validation error, phone<br>_Positive_ | Mobile | `field_operator` | Cause one error in each language. | The message is in the chosen language. | A raw code or wrong language appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-007**<br>Refusal<br>_Positive_ | Web | `supervisor` | Cause one `409` refusal in each language. | The reason is in the chosen language. | A raw code appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-008**<br>Alert text<br>_Positive_ | Mobile | `field_operator` | Open one alert in each language. | The alert is in the chosen language. | It is untranslated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-009**<br>Status names<br>_Positive_ | Web | `supervisor` | Open irrigation plans in each language. | Statuses are words in the chosen language. | A raw code such as `pending_approval` appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-010**<br>Dates and numbers<br>_Positive_ | Web | `manager` | Compare a date and a large number in each language. | Both follow the chosen language. | The format does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-011**<br>Themes, web<br>_Positive_ | Web | `manager` | Switch between light and dark. | All text is readable in both. | Text is unreadable or cut off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-012**<br>Themes, phone<br>_Positive_ | Mobile | `field_operator` | Switch between light and dark. | All text is readable in both. | Text is unreadable or cut off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-34-013**<br>Language switch offline<br>_Positive_ | Web | `manager` | Go offline and switch language. | The web keeps its current language. | The page breaks or shows key names. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section I — Formula and calculation checks

Recalculate by hand from the inputs shown in the trace, using the formula reference in `about_project.md` §1.6. Allow only rounding differences. Use the worked example to check your own arithmetic first. Many parameters are still placeholders, so these rows prove the arithmetic and not the agronomy.

<a id="ba-35"></a>

#### BA-35: Water balance

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; `water_balance@1` in force
- **Story flow:**
  1. Open a complete snapshot trace and recalculate it.
  2. **Example:** opening 90 mm, rain 20, runoff 0.1, irrigation 10, ET0 5, Kc 1.1, field capacity 110, drainage cap 10.
  3. Add a late reading for an earlier day.
- **The story fails if:** A difference beyond rounding, closing above field capacity, an old run overwritten, or `water_balance@2` active without sign-off.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-35-001**<br>Real day matches<br>_Positive_ | Web | `supervisor` | Open a complete snapshot trace and recalculate it by hand. | The closing storage matches within rounding. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-002**<br>Effective rain<br>_Positive_ | Web | `supervisor`; example values | Use rain 20 and runoff 0.1. | Effective rain is 18 mm. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-003**<br>Crop water use<br>_Positive_ | Web | `supervisor`; example values | Use ET0 5 and Kc 1.1. | ETc is 5.5 mm. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-004**<br>Available water<br>_Positive_ | Web | `supervisor`; example values | Use opening 90, effective rain 18, irrigation 10 and ETc 5.5. | Available water is 112.5 mm. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-005**<br>Drainage<br>_Positive_ | Web | `supervisor`; example values | Use field capacity 110 and drainage cap 10. | Drainage is 2.5 mm. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-006**<br>Closing storage<br>_Positive_ | Web | `supervisor`; example values | Finish the example. | Closing storage is 110 mm, not above field capacity. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-007**<br>Missing ET0<br>_Blank vs zero_ | Web | `supervisor` | Run a day without ET0. | The run is incomplete and names the input. | ET0 counts as 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-008**<br>Late reading<br>_Positive_ | Web | `supervisor` | Add a late reading for an earlier day. | That day and the following days are recalculated. | Later days keep old values. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-009**<br>Old runs remain<br>_Unchangeable_ | Web | `supervisor` | Open the earlier run after the recalculation. | The earlier run is unchanged. | It is overwritten. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-010**<br>Version 2 is not active<br>_Refusal_ | Web | `manager` | Look at the version in force. | `water_balance@1` is in force. | `water_balance@2` is active without sign-off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-35-011**<br>Operator starts a run<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/runs`. | The answer is `403`. | A run is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-36"></a>

#### BA-36: Crop heat units, nutrients and hydroponics

- **Surface:** Web
- **Roles:** `supervisor`, `agronomist`
- **Preconditions:** RLS, Seed; horticulture on
- **Story flow:**
  1. **Crops**: open the zone agronomy, nutrient and hydroponic traces.
  2. **Examples:** Tmax 32 (upper limit 30), Tmin 22, base 10; 100 kg P₂O₅ and 100 kg K₂O.
  3. Enter a nutrient reading above the EC limit with the source-water EC blank.
- **The story fails if:** Oxide and element are mixed, a blank EC counts as 0, or yield is invented.
- **Story result (8 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-36-001**<br>Heat units<br>_Positive_ | Web | `supervisor`; example values | Use Tmax 32 (upper limit 30), Tmin 22, base 10. | The result is 16 °C·d. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-002**<br>Phosphorus<br>_Positive_ | Web | `supervisor`; example values | Use 100 kg P₂O₅. | The result is 43.64 kg P. | Oxide and element are mixed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-003**<br>Potassium<br>_Positive_ | Web | `supervisor`; example values | Use 100 kg K₂O. | The result is 83.01 kg K. | Oxide and element are mixed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-004**<br>Real agronomy trace<br>_Positive_ | Web | `supervisor` | **Crops**: recalculate one zone agronomy trace. | The figures match within rounding. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-005**<br>Agronomist reads the trace<br>_Positive_ | Web | `agronomist` | **Crops**: open the same trace. | The trace opens. | The trace is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-006**<br>Yield without its inputs<br>_Blank vs zero_ | Web | `supervisor`; `water_balance@1` in force | Open the yield estimate. | The yield is incomplete. | A yield is invented. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-007**<br>Blank source-water EC<br>_Blank vs zero_ | Web | `supervisor` | Enter a nutrient reading above the EC limit with the source-water EC blank. | The dilution advice is skipped. | The blank counts as 0 and a dilution is advised. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-36-008**<br>Disease risk wording<br>_Positive_ | Web | `agronomist` | Open the disease risk. | It is marked as not a diagnosis. | It reads as a diagnosis. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-37"></a>

#### BA-37: Heat stress, ration and feed conversion

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; pen climate sensor
- **Story flow:**
  1. **Livestock → Pens and climate**: open the heat trace.
  2. **Example:** 34 °C, 70 % humidity.
  3. Check expected feed, feed days left and FCR for a meat herd, then a dairy herd.
  4. Detach the pen sensor.
- **The story fails if:** Wrong arithmetic, FCR on a dairy herd, or a heat alert from old readings.
- **Story result (7 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-37-001**<br>Heat index<br>_Positive_ | Web | `supervisor`; example values | **Livestock → Pens and climate**: use 34 °C and 70 % humidity. | THI is 87.4. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-002**<br>Expected feed<br>_Positive_ | Web | `supervisor` | Recalculate expected feed for one herd. | It matches the plan and the head count. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-003**<br>Feed days left<br>_Positive_ | Web | `supervisor` | Recalculate the feed days left. | It matches the stock and the daily need. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-004**<br>FCR of a meat herd<br>_Positive_ | Web | `supervisor` | Recalculate the FCR. | It matches feed ÷ weight gain. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-005**<br>FCR of a dairy herd<br>_Blank vs zero_ | Web | `supervisor` | Open the FCR of a dairy herd. | The FCR is skipped. | A number is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-006**<br>Sensor detached<br>_Blank vs zero_ | Web | `supervisor` | Detach the pen sensor and run again. | The heat result is "incomplete". | The old reading is used, or THI is 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-37-007**<br>No alert from old readings<br>_Refusal_ | Web | `supervisor` | Look at the heat alerts after detaching. | No alert was opened or closed by that run. | An alert changed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-38"></a>

#### BA-38: Pond ammonia and growth

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; aquaculture on
- **Story flow:**
  1. Enter TAN, temperature and pH together; open the trace.
  2. **Example:** TAN 2 mg/L, 28 °C, pH 8.
  3. Repeat with pH blank.
  4. Check **Estimated biomass & feed advice**. **Example:** 100 g sample 5 days ago, 3 % a day, 1,000 fish, 4 % feed.
- **The story fails if:** Ammonia is calculated without pH, or feed is advised in unsafe water.
- **Story result (8 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-38-001**<br>Ammonia example<br>_Positive_ | Web | `supervisor` | Enter TAN 2 mg/L, 28 °C and pH 8. | NH₃-N is 0.131 mg/L. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-002**<br>Blank pH<br>_Blank vs zero_ | Web | `supervisor` | Enter the same reading without pH. | The result is incomplete. | Ammonia is calculated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-003**<br>Weight example<br>_Positive_ | Web | `supervisor`; example values | **Estimated biomass & feed advice**: 100 g sample 5 days ago, 3 % a day. | The weight is 115.9 g. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-004**<br>Biomass example<br>_Positive_ | Web | `supervisor`; example values | Use 1,000 fish. | The biomass is 115.9 kg. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-005**<br>Feed example<br>_Positive_ | Web | `supervisor`; example values | Use 4 % feed. | The feed is 4.64 kg. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-006**<br>Unsafe water<br>_Refusal_ | Web | `supervisor` | Open the advice while the water is outside its limits. | No feed amount is advised. | A feed amount is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-007**<br>Old sample<br>_Refusal_ | Web | `supervisor` | Open the advice with a sample that is too old. | No feed amount is advised. | A feed amount is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-38-008**<br>Operator starts a run<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/aquaculture/water-units/{unitId}/water-quality/run`. | The answer is `403`. | A run is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-39"></a>

#### BA-39: Mill gap and payable weight

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Harvest check → Trips**: recalculate one trip and one payment.
  2. **Example:** 5,000 kg expected, 4,850 kg net.
  3. Remove the average bunch weight for a block.
- **The story fails if:** The sign is wrong, or a missing bunch weight gives a gap.
- **Story result (4 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-39-001**<br>Gap example<br>_Positive_ | Web | `supervisor`; example values | **Harvest check → Trips**: 5,000 kg expected, 4,850 kg net. | The gap is −3 %. | Another value, or the sign is wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-39-002**<br>Payable weight<br>_Positive_ | Web | `supervisor` | Recalculate one payment. | Payable weight is net minus deductions. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-39-003**<br>Amount<br>_Positive_ | Web | `manager` | Recalculate the amount of the same payment. | The amount is payable weight × price. | A larger difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-39-004**<br>No bunch weight<br>_Blank vs zero_ | Web | `supervisor` | Open a trip for a block without an average bunch weight. | The gap is `—`. | A gap is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-40"></a>

#### BA-40: Cost per kilogram and break-even

- **Surface:** Web
- **Roles:** `manager`
- **Preconditions:** RLS, Seed; finance on
- **Story flow:**
  1. **Finance → Batch costing**: open a batch, herd, lot and pond.
  2. Add up the cost groups by hand.
  3. Include one unpriced stock issue and one unsettled feeding.
  4. Record by-product income.
  5. Check a shared-space rule with weights of 60 and 30.
- **The story fails if:** A missing cost counts as 0, fuel or feed counts twice, or a by-product lowers the unit cost.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-40-001**<br>Crop batch cost<br>_Positive_ | Web | `manager` | **Finance → Batch costing**: open a batch and add up the groups. | The total matches your sum. | A difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-002**<br>Herd cost<br>_Positive_ | Web | `manager` | Open a herd and add up the groups. | The total matches your sum. | A difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-003**<br>Lot cost<br>_Positive_ | Web | `manager` | Open a lot and add up the groups. | The total matches your sum. | A difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-004**<br>Pond cost<br>_Positive_ | Web | `manager` | Open a pond and add up the groups. | The total matches your sum. | A difference remains. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-005**<br>Unpriced stock issue<br>_Blank vs zero_ | Web | `manager` | Include one unpriced stock issue. | The missing price is named and there is no unit cost. | The missing price counts as 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-006**<br>Unsettled feeding<br>_Blank vs zero_ | Web | `manager` | Include one unsettled feeding. | The feeding is named and there is no unit cost. | The feeding counts as 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-007**<br>Nothing counts twice<br>_Positive_ | Web | `manager` | Look for the same fuel or feed in two groups. | Each cost is in one group. | A cost is in two groups. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-008**<br>By-product income<br>_Positive_ | Web | `manager` | Record by-product income. | It is on its own line and the unit cost is unchanged. | The unit cost falls. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-009**<br>Wrong shared-space weights<br>_Refusal_ | Web | `manager` | Save weights of 60 and 30. | The save is refused. | The rule is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-010**<br>Supervisor reads costs<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/finance/costing/{subjectType}/{subjectId}`. | The answer is `403`. | Any amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-40-011**<br>Operator reads costs<br>_Refusal_ | API | `field_operator` | The same call as operator. | The answer is `403`. | Any amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-41"></a>

#### BA-41: Carcass, cold room and compost

- **Surface:** Web
- **Roles:** `supervisor`; `manager` for cost
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Carcass & Cold Lots**: enter cuts that are 2 kg short of the chilled weight.
  2. **Cold Room Physics & MKT**: open the trace; include a defrost window.
  3. Run the daily shrink twice.
  4. **Fertilizer**: open the compost analysis with one unmeasured input.
- **The story fails if:** Shrink is posted twice, a mass gap is not flagged, or an estimate looks measured.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-41-001**<br>Mass gap<br>_Positive_ | Web | `supervisor` | **Carcass & Cold Lots**: enter cuts 2 kg short of the chilled weight. | The 2 kg gap is flagged. | The gap is hidden. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-002**<br>Cold room trace<br>_Positive_ | Web | `supervisor` | **Cold Room Physics & MKT**: open the trace. | The trace shows its inputs and steps. | The trace is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-003**<br>Defrost window<br>_Refusal_ | Web | `supervisor` | Include warm readings inside the defrost window. | No temperature alert opens. | An alert opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-004**<br>Shrink once a day<br>_Repeat_ | Web | `supervisor` | Run the daily shrink twice. | One shrink is posted for the day. | Two are posted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-005**<br>No shrink on the entry day<br>_Refusal_ | Web | `supervisor` | Run the shrink on the day a lot came in. | No shrink is posted for that lot. | A shrink is posted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-006**<br>Compost nutrients<br>_Positive_ | Web | `supervisor` | **Fertilizer**: open the compost analysis. | P and K are kept and only N is lost. | P or K falls. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-007**<br>Unmeasured compost input<br>_Blank vs zero_ | Web | `supervisor` | Include one unmeasured input. | The result is marked as an estimate. | It looks measured. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-008**<br>Supervisor reads cold-room rates<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/cold-chain/rooms/{roomId}/rates`. | The answer is `403`. | A rate is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-41-009**<br>Manager reads cold-room cost<br>_Positive_ | Web | `manager` | Open the unit cost of the cold room. | The cost is shown with its inputs. | The cost is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section J — IoT, telemetry and trackers

Simulated data is enough for a first pass. Live hardware rows stay BLOCKED until real devices are tested.

<a id="ba-42"></a>

#### BA-42: Register a device and receive data

- **Surface:** Web, API
- **Roles:** `manager`; device key
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Devices**: add a device, copy its key, attach it to a zone.
  2. Send a reading to `POST /api/v1/ingest`; send it again.
  3. Send an impossible value, then a wrong key.
  4. Move the device to another zone and back.
- **The story fails if:** Duplicates, a bad value shown as real or as 0, or data accepted with a wrong key.
- **Story result (15 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-42-001**<br>Add a device<br>_Positive_ | Web | `manager` | **Devices**: add a device and copy its key. | The device is listed. | The device or its key is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-002**<br>Attach a device<br>_Positive_ | Web | `manager` | Attach it to a zone. | The zone is shown on the device. | The zone is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-003**<br>Supervisor adds a device<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/devices`. | The answer is `403`. | A device is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-004**<br>Operator adds a device<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/devices`. | The answer is `403`. | A device is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-005**<br>Reading arrives<br>_Positive_ | API | Device key | Send a reading to `POST /api/v1/ingest`. | It is shown in **Sensors**. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-006**<br>Same reading twice<br>_Repeat_ | API | Device key | Send the same reading again. | **Sensors** still shows it once. | It is duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-007**<br>Impossible value<br>_Blank vs zero_ | API | Device key | Send an impossible value. | It is stored as missing, with a reason. | It looks real, or is 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-008**<br>Wrong key<br>_Refusal_ | API | Wrong device key | Send a reading. | The reading is refused. | It is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-009**<br>Move and return<br>_Unchangeable_ | Web | `manager` | Move the device to another zone and back; open its history. | Every move is listed. | A move is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-010**<br>Watch Station advisory smoke check<br>_Positive / Safety_ | Web | `field_operator`, `supervisor` | Open **Land & water → Watch Station** with simulated and real/missing devices; check KPIs, map, Needs Attention queue, and suggestions as both roles. | Non-actuation disclosure is visible; missing/unloaded KPIs show `—` (never `0`); simulated markers show the **Simulated** badge; **Approve Plan & Dispatch Crew** is hidden below `supervisor` and never triggers physical hardware. | Any actuator control appears, a missing KPI shows `0`, simulated markers lack the badge, or `field_operator` sees dispatch actions. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-011**<br>Opt-in actuation (`iot_actuation`) gate & interlocks<br>_Refusal / Safety_ | Web, API | `supervisor`, `manager`, `owner` | With `iot_actuation` OFF, call `GET /farms/{farmId}/actuation/overview`. Then enable `iot_actuation` as `owner`, check menu as `supervisor` vs `manager`, and test Emergency Stop + blocked command log. | OFF returns `403`; `supervisor` cannot see **Actuation**; `manager`/`owner` see the **NON-ADVISORY** badge, two-step **Emergency Stop**, and immutable command log while `BA-08-013` advisory approval remains non-actuating. | Route opens when disabled, `supervisor` accesses console, or `BA-08-013` triggers hardware. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-012**<br>Collar immobility / dropped-collar cue<br>_Positive / Non-diagnostic_ | Web, API | `field_operator`, `supervisor` | Send stationary `ANIMAL_COLLAR` fixes within 8 m for over 120 min, then check `GET /farms/{farmId}/positions` and **Watch Station**. Send a move > 8 m and re-check. | Stationary collar sets `immobile: true`, shows **Stationary cue** with duration and last GPS pin, preserves `null` accuracy (`—`) and `simulated` label, and resets on movement without veterinary diagnosis. | Jitter triggers false cue, missing accuracy becomes `0`, simulated label disappears, or movement fails to reset. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-013**<br>Stationary device pinning & route-to-device<br>_Positive / Blank vs zero_ | Web, Mobile, API | `manager`, `field_operator` | Pin a stationary sensor (`PATCH /farms/{farmId}/devices/{id}/pin`) with `installLat`, `installLon`, and `landmarkNote`; move it to another zone; check Attachment History, `DeviceDetailDrawer` **Open in Maps**, and `GeoBearing` offline bearing. | Historical pin stays on the old interval; unpinned devices show `—` (never `0, 0`); single-coord payloads return `400`; offline distance/bearing return `—` when coords missing. | Pin lost on move, unpinned shows `0, 0`, or partial coords accepted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-014**<br>Rain-event duration & intensity rollups<br>_Positive / Blank vs zero_ | API | `field_operator`, `agronomist` | Call `GET /farms/{farmId}/sensors/rain-events?days=7&dryGapMinutes=60&includeSimulated=false`, then repeat with `includeSimulated=true`. | Intervals within dry gap merge with exact `durationMin`, `totalMm`, and `peakIntensityMmHr`; gaps > dry gap split; missing/zero rows never create events; simulated rows excluded by default and labeled `simulated`/`mixed` when included. | Missing becomes `0`, simulated leaks into live summary, or dry-gap merging fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-42-015**<br>Livestock raining-outside awareness cue<br>_Positive / Non-diagnostic_ | Web, API | `field_operator`, `supervisor` | With a fresh `ANIMAL_COLLAR` fix and sustained live rain (`>= 15 min`), inspect `GET /farms/{farmId}/positions` and **Watch Station**. Repeat with brief rain (`< 15 min`), stale fix, or `simulated` rain. | Sustained live rain sets `rainingOutsideCue: true` with **Rain exposure cue** badge and `rainMmWindow`; brief/stale/simulated stay unflagged; missing shows `—`; zero actuator commands exist. | Brief/simulated rain triggers live cue, stale fix triggers cue, or any gate/barn command appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-43"></a>

#### BA-43: Silent sensor, low battery and drift

- **Surface:** Web, Mobile
- **Roles:** `field_operator`, `supervisor`
- **Preconditions:** RLS, Seed; simulator
- **Story flow:**
  1. Run the `sensor_silent`, `battery_drain` and `sensor_bias` scenarios, resetting the database between them.
  2. Check **Devices**, **Sensors** and **Alerts**.
  3. Phone: **Sensors → Device health**.
- **The story fails if:** A silent device looks healthy, or battery days are guessed.
- **Story result (6 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-43-001**<br>Silent device<br>_Positive_ | Web | `field_operator`; `sensor_silent` | Run the scenario; open **Devices**. | The device is stale. | It looks healthy. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-43-002**<br>Battery days<br>_Positive_ | Web | `field_operator`; `battery_drain` | Reset the database, run the scenario and open **Devices**. | Battery days are estimated. | There is no estimate although there are enough readings. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-43-003**<br>Too few battery readings<br>_Blank vs zero_ | Web | `field_operator` | Open a device with few battery readings. | Battery days show `—`. | A number is guessed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-43-004**<br>Drift alert<br>_Positive_ | Web | `supervisor`; `sensor_bias` | Reset the database, run the scenario and open **Alerts**. | One drift alert is open. | There is none, or more than one. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-43-005**<br>Phone order<br>_Positive_ | Mobile | `field_operator` | **Sensors → Device health**. | Low batteries come first, then silent devices. | The order is different. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-43-006**<br>Simulated label<br>_Positive_ | Web | `field_operator` | Look at a simulated device. | It is labelled as simulated. | It looks real. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-44"></a>

#### BA-44: An animal leaves its paddock

- **Surface:** Web
- **Roles:** `supervisor`
- **Preconditions:** RLS, Seed; `BUMI_SIM_FARM=1`
- **Story flow:**
  1. Run the full-farm simulator live with `--escape=SIM-COL-01`.
  2. Watch **Map** and **Alerts** for about 30 minutes.
  3. Open the collar's paddock-exit history.
- **The story fails if:** No alert, repeated alerts, or an alert that never closes.
- **Story result (5 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-44-001**<br>Trail leaves the paddock<br>_Positive_ | Web | `supervisor` | Run the full-farm simulator live with `--escape=SIM-COL-01`; watch **Map**. | The trail crosses the paddock line. | The trail stays inside or is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-44-002**<br>Exit alert<br>_Positive_ | Web | `supervisor` | Watch **Alerts**. | One alert opens. | There is none, or it repeats. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-44-003**<br>Alert closes<br>_Positive_ | Web | `supervisor` | Wait for the return. | The alert closes. | It stays open. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-44-004**<br>Exit history<br>_Unchangeable_ | Web | `supervisor` | Open the collar's paddock-exit history. | The exit and return times are listed. | A time is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-44-005**<br>Missing accuracy<br>_Blank vs zero_ | Web | `supervisor` | Open a position without accuracy. | Accuracy shows `—`. | It shows 0 m. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-45"></a>

#### BA-45: Gateway messages (MQTT)

- **Surface:** API, field hardware
- **Roles:** QA lead
- **Preconditions:** RLS; broker and `mqtt-keys.properties`
- **Story flow:**
  1. Publish to `bumi/{serial}/readings` and `bumi/{serial}/positions`.
  2. Publish one broken message and one with an unknown serial.
  3. Watch the broker for messages sent by the app.
- **The story fails if:** One bad device stops the bridge, or any downward message appears.
- **Story result (5 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-45-001**<br>Reading by MQTT<br>_Positive_ | API | QA lead | Publish to `bumi/{serial}/readings`. | The reading is stored. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-45-002**<br>Position by MQTT<br>_Positive_ | API | QA lead | Publish to `bumi/{serial}/positions`. | The position is stored. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-45-003**<br>Broken message<br>_Refusal_ | API | QA lead | Publish one broken message, then a good one. | The bad one is counted and the good one is stored. | The bridge stops. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-45-004**<br>Unknown serial<br>_Refusal_ | API | QA lead | Publish with an unknown serial, then a good message. | The unknown one is counted and the good one is stored. | The bridge stops, or unknown data is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-45-005**<br>No command to devices<br>_Refusal_ | API | QA lead | Watch the broker for messages sent by the app. | There are none. | Any downward message appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section K — Remaining web and phone workflows

<a id="ba-46"></a>

#### BA-46: Sign in by email or phone number

- **Surface:** Web, Mobile
- **Roles:** All roles
- **Preconditions:** RLS; SMS provider configured
- **Story flow:**
  1. Sign in by email and by SMS code.
  2. Ask for a code for an unknown number.
  3. Enter wrong codes until refused.
  4. Change your display name.
  5. Phone: turn on fingerprint or face unlock and restart offline.
- **The story fails if:** The app reveals whether a number is registered, or codes can be guessed without limit. Mark the SMS part BLOCKED without a provider.
- **Story result (8 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-46-001**<br>Email on the web<br>_Positive_ | Web | `field_operator` | Sign in by email. | The assigned farms open. | Sign-in fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-002**<br>Email on the phone<br>_Positive_ | Mobile | `field_operator` | Sign in by email. | The assigned farms open. | Sign-in fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-003**<br>SMS on the web<br>_Positive_ | Web | `field_operator`; SMS provider | Sign in by SMS code. | The same farms open as by email. | Sign-in fails, or other farms open. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-004**<br>SMS on the phone<br>_Positive_ | Mobile | `field_operator`; SMS provider | Sign in by SMS code. | The same farms open as by email. | Sign-in fails, or other farms open. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-005**<br>Unknown number<br>_Refusal_ | Web | Nobody signed in; SMS provider | Ask for a code for an unknown number. | The answer is the same as for a known number. | It reveals whether the number is registered. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-006**<br>Wrong codes<br>_Refusal_ | Web | Nobody signed in; SMS provider | Enter wrong codes until refused. | A waiting time is imposed. | Tries are unlimited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-007**<br>New display name<br>_Positive_ | Web | `field_operator` | Change your display name and save a new record. | The new name is on the record. | The old name is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-46-008**<br>Biometric unlock offline<br>_Positive_ | Mobile | `field_operator` | Turn on fingerprint or face unlock; restart offline. | The app unlocks. | The worker is locked out. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-47"></a>

#### BA-47: Set up a new farm

- **Surface:** Web
- **Roles:** `owner`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Field setup**: add a farm, blocks, zones, a batch and a water line; include a soilless zone.
  2. Import a CSV with a duplicate code, a negative area and a blank area.
  3. Apply a module preset.
  4. Rename, retire and restore a zone.
  5. Run **Activate due batches**.
- **The story fails if:** A bad row is imported, a retire deletes history, or a preset turns a module off.
- **Story result (17 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-47-001**<br>New farm<br>_Positive_ | Web | `owner` | **Field setup**: add a farm. | The farm is listed. | The farm is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-002**<br>New block<br>_Positive_ | Web | `manager` | Add a block. | The block is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-003**<br>New zone<br>_Positive_ | Web | `manager` | Add a zone in that block. | The zone is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-004**<br>New soilless zone<br>_Positive_ | Web | `manager` | Add a soilless zone. | The zone is listed as soilless. | It is missing, or treated as soil. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-005**<br>New crop batch<br>_Positive_ | Web | `manager` | Add a batch to the zone. | The batch is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-006**<br>New water line<br>_Positive_ | Web | `manager` | Add a water line. | The line is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-007**<br>Progress checklist<br>_Positive_ | Web | `manager` | Watch the checklist while adding. | A step is ticked when it is done. | The checklist does not follow. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-008**<br>Supervisor adds a zone<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/zones`. | The answer is `403`. | A zone is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-009**<br>Duplicate code in a CSV<br>_Refusal_ | Web | `manager` | Import a CSV with a duplicate code. | The row is reported before import. | The row is imported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-010**<br>Negative area in a CSV<br>_Refusal_ | Web | `manager` | Import a CSV with a negative area. | The row is reported before import. | The row is imported. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-011**<br>Blank area in a CSV<br>_Blank vs zero_ | Web | `manager` | Import a CSV with a blank area. | The area shows `—`. | It shows `0`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-012**<br>Module preset<br>_Positive_ | Web | `owner` | Apply a preset and confirm. | The modules of the preset are on. | They change before confirmation. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-013**<br>Preset turns nothing off<br>_Refusal_ | Web | `owner` | Apply a preset while another module is on. | The other module stays on. | It is turned off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-014**<br>Rename a zone<br>_Positive_ | Web | `manager` | Rename a zone. | The new name is shown. | The old name stays. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-015**<br>Retire a zone<br>_Unchangeable_ | Web | `manager` | Retire a zone with readings. | Its history is still readable. | History is deleted. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-016**<br>Restore a zone<br>_Positive_ | Web | `manager` | Restore the retired zone. | The zone is active again. | It cannot be restored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-47-017**<br>Due batches<br>_Positive_ | Web | `manager` | **Activate due batches**. | Batches due by farm time become active. | A due batch stays planned, or a later one starts. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-48"></a>

#### BA-48: Start of the day

- **Surface:** Web, Mobile
- **Roles:** `field_operator`, `supervisor`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Web: **Today**, **Morning round** and **Calendar**.
  2. **Log shift handover**.
  3. **Copy for WhatsApp** and **Print A4**.
  4. Press `Ctrl+K`; open the wallboard.
  5. Phone: My Work, **Still missing today**, **Water advice**, weather, then **Copy Briefing** offline.
- **The story fails if:** "All clear" shows while data is missing, or the two apps disagree.
- **Story result (15 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-48-001**<br>Today<br>_Positive_ | Web | `supervisor` | Open **Today**. | The figures match their source pages. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-002**<br>Morning round<br>_Positive_ | Web | `field_operator` | Open **Morning round**. | The day's checks are listed. | The page is empty or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-003**<br>Calendar<br>_Positive_ | Web | `supervisor` | Open **Calendar**. | Planned work is on the right day. | An item is missing or on a wrong day. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-004**<br>Handover<br>_Positive_ | Web | `field_operator` | **Log shift handover**. | The note is listed with person and time. | The note is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-005**<br>Handover cannot be edited<br>_Unchangeable_ | Web | `field_operator` | Look for an edit action on the note. | There is none. | The note can be edited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-006**<br>Copy for WhatsApp<br>_Positive_ | Web | `supervisor` | **Copy for WhatsApp** and paste it. | The text matches the page. | Text is missing or different. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-007**<br>Print<br>_Positive_ | Web | `supervisor` | **Print A4**. | The print is complete and readable. | Parts are cut off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-008**<br>Quick search<br>_Positive_ | Web | `supervisor` | Press `Ctrl+K` and open a page. | The page opens. | The search does not open. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-009**<br>Wallboard<br>_Positive_ | Web | `supervisor` | Open the wallboard. | The figures match **Today**. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-010**<br>My Work<br>_Positive_ | Mobile | `field_operator` | Sync; compare My Work with the web. | The counts are the same. | The two apps disagree. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-011**<br>Section not loaded<br>_Blank vs zero_ | Web | `supervisor` | Block one request and reload **Today**. | The section says it is unavailable. | It says "All clear" or 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-012**<br>Still missing today<br>_Positive_ | Mobile | `field_operator` | Leave one zone without a reading. | The zone is under **Still missing today**. | The zone is missing from the list. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-013**<br>Water advice without data<br>_Blank vs zero_ | Mobile | `field_operator` | Open **Water advice** for a zone without data. | No amount is shown. | It shows 0 mm. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-014**<br>Spray window<br>_Blank vs zero_ | Mobile | `field_operator` | Look at the weather of a day with missing data. | The spray window badge is absent. | The badge appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-48-015**<br>Briefing offline<br>_Positive_ | Mobile | `supervisor` | Airplane Mode on; **Copy Briefing**. | The text is copied with its data time. | The copy fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-49"></a>

#### BA-49: Work orders and reports

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Phone, supervisor: **New work order** with checklist, hint and assignee, offline.
  2. Worker: **Start work**, tick items, add a photo, complete.
  3. Web: tag another order **Rain-delayed** on a day without rain data.
  4. Phone: send a report, then open **Past reports**.
- **The story fails if:** Steps are lost or repeated, or missing rain shows 0 mm.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-49-001**<br>Create an order offline<br>_Positive_ | Mobile | `supervisor` | Offline, **New work order** with checklist, hint and assignee; sync. | The order is on the web. | The order is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-002**<br>Order arrives once<br>_Repeat_ | Mobile | `field_operator` | Sync and look for the order. | The worker sees it once. | It is missing or repeated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-003**<br>Start work<br>_Positive_ | Mobile | `field_operator` | **Start work**. | The order shows as started. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-004**<br>Complete with a photo<br>_Positive_ | Mobile | `field_operator` | Tick the items, add a photo and complete. | The web shows it finished with the photo. | A tick or the photo is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-005**<br>Operator creates an order<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/work-orders`. | The answer is `403`. | An order is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-006**<br>Rain delay without rain data<br>_Blank vs zero_ | Web | `supervisor` | Tag another order **Rain-delayed** on a day without rain data. | The tag reads "Rain-delayed · —". | It reads 0 mm. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-007**<br>Delay a finished order<br>_Refusal_ | Web | `supervisor` | Tag the finished order. | The tag is refused. | The order is delayed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-008**<br>Report<br>_Positive_ | Mobile | `field_operator` | Send a report and open **Past reports**. | The report is listed. | The report is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-49-009**<br>Unanswered question<br>_Blank vs zero_ | Web | `supervisor` | Open a report with one question left open. | It reads "Not answered". | It reads "No" or 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-50"></a>

#### BA-50: Crews and contractor jobs

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `manager`, `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Work → Crews**: record attendance and piece output.
  2. **Contractor jobs**: phone progress with photo, offline.
  3. Approve without a photo and without a reason.
  4. Manager: **Record expense**, twice.
  5. Read the job as operator.
- **The story fails if:** An expense is linked to an unapproved job, or pay is visible to an operator.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-50-001**<br>Attendance<br>_Positive_ | Web | `supervisor` | **Work → Crews**: record attendance. | The worker is listed for the day. | The entry is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-002**<br>Piece output<br>_Positive_ | Web | `supervisor` | Record piece output. | The output is listed for the worker. | The entry is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-003**<br>Progress offline<br>_Positive_ | Mobile | `field_operator` | **Contractor jobs**: record progress with a photo offline; sync. | The progress and photo are on the web. | Either is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-004**<br>Approve without photo or reason<br>_Refusal_ | Web | `supervisor` | Approve a job without both. | The approval is refused. | The job is approved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-005**<br>Approve with a reason<br>_Positive_ | Web | `supervisor` | Approve the same job with a written reason. | The job is approved. | The approval is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-006**<br>Operator approves<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/crews/contractor-jobs/{jobId}/sign-off`. | The answer is `403`. | The job is approved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-007**<br>Expense for an unapproved job<br>_Refusal_ | Web | `manager` | **Record expense** on a job that is not approved. | The expense is refused. | The expense is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-008**<br>Expense for an approved job<br>_Positive_ | Web | `manager` | **Record expense** on the approved job. | The expense is stored. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-009**<br>Second expense<br>_Repeat_ | Web | `manager` | **Record expense** again. | The second one is refused. | Two expenses are stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-010**<br>Operator sees no pay<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/crews/contractor-jobs/{jobId}`. | No amount is returned. | Pay is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-011**<br>Supervisor sees no pay<br>_Refusal_ | API | `supervisor` | The same call as supervisor. | No amount is returned. | Pay is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-50-012**<br>Supervisor reads earnings<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/crews/earnings`. | The answer is `403`. | Earnings are returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-51"></a>

#### BA-51: Equipment and backup power

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `field_operator`
- **Preconditions:** RLS, Seed; `GEN-01`, `GEN-02`
- **Story flow:**
  1. **Work → Equipment**: log hours and fuel from stock.
  2. Log on a retired machine.
  3. **Work → Backup power**: check runtime and unlinked assets.
  4. Phone, offline: log a failed drill without, then with, the problem found.
- **The story fails if:** Runtime is invented, or fuel is counted twice.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-51-001**<br>Log hours and fuel<br>_Positive_ | Web | `supervisor` | **Work → Equipment**: log hours and fuel from stock. | The log is listed. | The log is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-002**<br>Fuel leaves once<br>_Repeat_ | Web | `supervisor` | Look at **Inventory → Movement history**. | One fuel movement exists for the log. | There is none, or two. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-003**<br>Retired machine<br>_Refusal_ | Web | `supervisor` | Log hours on a retired machine. | The log is refused. | The log is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-004**<br>Runtime<br>_Positive_ | Web | `supervisor`; `GEN-01` | **Work → Backup power**: recalculate the runtime. | It is litres ÷ litres per hour. | Another value. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-005**<br>No burn rate<br>_Blank vs zero_ | Web | `supervisor`; a generator without a burn rate | Open its runtime. | It shows `—`. | A runtime is invented. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-006**<br>Unlinked assets<br>_Positive_ | Web | `supervisor` | Look at the unlinked assets. | Assets without backup power are listed. | One is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-007**<br>Failed drill without a problem<br>_Refusal_ | Mobile | `field_operator` | Offline, log a failed drill without a description. | The save is refused. | The drill is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-008**<br>Failed drill with a problem<br>_Positive_ | Mobile | `field_operator` | Add the problem found; save; sync. | The drill is on the web. | The drill is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-009**<br>Operator changes a specification<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/backup-power/generators/{equipmentId}/spec-versions`. | The answer is `403`. | A version is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-51-010**<br>No machine is started<br>_Refusal_ | Web | `supervisor` | Look for a start action. | There is none. | The app can start a generator. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-52"></a>

#### BA-52: Vaccination, trips and Qurban

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `vet`, `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Livestock → Vaccination**: record a batch of doses, then postpone one with a reason.
  2. **Trips**: create a sale trip with an animal under withdrawal, then a clean one.
  3. Receive a trip on another farm.
  4. **Qurban Planner**: reserve one animal twice.
  5. Phone: **Vaccination due** and **Movement trips**.
- **The story fails if:** A held animal leaves, or head counts are wrong on either farm.
- **Story result (13 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-52-001**<br>Record doses, supervisor<br>_Positive_ | Web | `supervisor` | **Livestock → Vaccination**: record a batch of doses. | The due list is updated. | The animals are still due. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-002**<br>Record a dose, vet<br>_Positive_ | Web | `vet` | Record one dose. | The dose is stored under the vet's name. | It is refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-003**<br>Postpone with a reason<br>_Positive_ | Web | `supervisor` | Postpone one dose with a reason. | The new date and reason are shown. | The reason is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-004**<br>Operator postpones<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/livestock/vaccinations/postpone`. | The answer is `403`. | The dose is postponed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-005**<br>No stock item<br>_Blank vs zero_ | Web | `supervisor` | Open the dose needs for a vaccine without a stock item. | The stock shows `—`. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-006**<br>Animal under withdrawal<br>_Refusal_ | Web | `supervisor` | **Trips**: send off a sale trip with such an animal. | The trip cannot leave. | The animal leaves. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-007**<br>Clean trip with missing papers<br>_Positive_ | Web | `supervisor` | Send off a clean trip without all papers. | The trip leaves with a warning on record. | There is no warning. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-008**<br>Receive a trip<br>_Positive_ | Web | `supervisor` of the other farm | Receive the trip. | The head count rises there by the animals that arrived. | The count is wrong. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-009**<br>Head count moves once<br>_Repeat_ | Web | `supervisor` | Compare the sending farm before and after. | The count falls once. | It falls twice or not at all. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-010**<br>Reserve for Qurban<br>_Positive_ | Web | `supervisor` | **Qurban Planner**: reserve one animal. | The animal is reserved. | The reservation is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-011**<br>Reserve twice<br>_Refusal_ | Web | `supervisor` | Reserve the same animal again. | The second one is refused. | The animal has two buyers. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-012**<br>Due list on the phone<br>_Positive_ | Mobile | `field_operator` | Sync; open **Vaccination due**. | It matches the web. | The lists differ. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-52-013**<br>Trips on the phone<br>_Positive_ | Mobile | `field_operator` | Sync; open **Movement trips**. | The open trip is listed. | The trip is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-53"></a>

#### BA-53: Manure and biogas

- **Surface:** Web, Mobile
- **Roles:** `field_operator`, `supervisor`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Phone: **Collect Manure**, **Feed Digester** and **Gas & Power Log**.
  2. Collect from a pen under withdrawal.
  3. Web: spread a lot without nutrient values, then one with them.
  4. Check energy value on a day without a rate.
- **The story fails if:** Held manure reaches a field, or missing prices count as 0.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-53-001**<br>Collect manure<br>_Positive_ | Mobile | `field_operator` | Save **Collect Manure**; sync. | The lot is on the web. | The lot is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-002**<br>Feed the digester<br>_Positive_ | Mobile | `field_operator` | Save **Feed Digester**; sync. | The feed is on the web. | The feed is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-003**<br>Gas and power<br>_Positive_ | Mobile | `field_operator` | Save **Gas & Power Log**; sync. | The log is on the web. | The log is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-004**<br>Pen under withdrawal<br>_Positive_ | Mobile | `field_operator` | Collect manure from a pen under withdrawal. | The lot is on hold. | The lot is free to use. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-005**<br>Spread held manure<br>_Refusal_ | Web | `supervisor` | Spread the held lot. | The spread is refused. | Manure reaches a field. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-006**<br>Spread without nutrients<br>_Refusal_ | Web | `supervisor` | Spread a lot without N, P and K. | The spread is refused. | The spread is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-007**<br>Spread with nutrients<br>_Positive_ | Web | `supervisor` | Enter N, P and K and spread. | The block receives the nutrients. | The nutrients are missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-008**<br>Supervisor releases a lot<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/manure/lots/{id}/release`. | The answer is `403`. | The lot is released. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-009**<br>Day without a rate<br>_Blank vs zero_ | Web | `supervisor` | Open the energy value for a period with an unpriced day. | The total is `—`. | The missing price counts as 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-53-010**<br>Supervisor sets a rate<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/biogas/rates`. | The answer is `403`. | The rate is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-54"></a>

#### BA-54: Insect and mushroom batches

- **Surface:** Web
- **Roles:** `field_operator`, `supervisor`
- **Preconditions:** RLS; Bioconversion on
- **Story flow:**
  1. **Bioconversion & Mushrooms**: add a unit and batch, log a climate reading, then an empty one.
  2. Harvest larvae into a feed item and log the by-product.
  3. Feed animals from that lot before and after release.
- **The story fails if:** Unreleased larvae are fed, or the by-product changes the main yield.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-54-001**<br>New unit<br>_Positive_ | Web | `supervisor` | **Bioconversion & Mushrooms**: add a unit. | The unit is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-002**<br>New batch<br>_Positive_ | Web | `supervisor` | Add a batch to the unit. | The batch is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-003**<br>Operator adds a unit<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/bioconversion/units`. | The answer is `403`. | A unit is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-004**<br>Climate reading<br>_Positive_ | Web | `field_operator` | Log a climate reading. | The reading is listed. | The reading is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-005**<br>Empty climate reading<br>_Refusal_ | Web | `field_operator` | Save it with every field blank. | The save is refused. | An empty or zero reading is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-006**<br>Harvest larvae<br>_Positive_ | Web | `field_operator` | Harvest larvae into a feed item. | The feed lot starts on `QA_HOLD`. | The lot is free to use. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-007**<br>Feed before release<br>_Refusal_ | Web | `field_operator` | Feed animals from that lot. | The held lot is not used. | Unreleased larvae are fed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-008**<br>Feed after release<br>_Positive_ | Web | `supervisor` | Release the lot and feed from it. | The feeding uses the lot. | The lot is still refused. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-54-009**<br>By-product<br>_Positive_ | Web | `field_operator` | Log the by-product. | It is a separate lot and the main yield is unchanged. | The main yield changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-55"></a>

#### BA-55: Buy, receive and compare suppliers

- **Surface:** Web, Mobile
- **Roles:** `field_operator`, `supervisor`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Inventory → Purchasing**: create a request from a suggestion, approve it, order.
  2. Phone, offline: **Receive delivery**, short and with one expired line and a photo.
  3. Confirm the delivery; confirm again.
  4. Open the supplier scorecard.
- **The story fails if:** Stock rises before confirmation or twice, or an operator sees prices.
- **Story result (14 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-55-001**<br>Request from a suggestion<br>_Positive_ | Web | `supervisor` | **Inventory → Purchasing**: create a request from a suggestion. | The request is listed. | The request is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-002**<br>Supervisor approves<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/procurement/requests/{requestId}/approve`. | The answer is `403`. | The request is approved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-003**<br>Manager approves<br>_Positive_ | Web | `manager` | Approve the request. | The request shows as approved. | The status does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-004**<br>Order from the request<br>_Positive_ | Web | `manager` | Order the approved request. | The order links to the request. | The link is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-005**<br>Receive offline<br>_Positive_ | Mobile | `field_operator` | Offline, **Receive delivery** with a photo; sync. | The delivery waits for confirmation on the web. | The delivery or photo is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-006**<br>No stock before confirmation<br>_Refusal_ | Web | `supervisor` | Look at the stock before confirming. | The stock is unchanged. | The stock has risen. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-007**<br>Short line<br>_Positive_ | Web | `supervisor` | Look at the line that came short. | It is flagged as short. | It is not flagged. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-008**<br>Expired line<br>_Positive_ | Web | `supervisor` | Look at the line with a past expiry. | It is flagged as expired. | It is not flagged. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-009**<br>Confirm<br>_Positive_ | Web | `supervisor` | Confirm the delivery. | Stock rises by the accepted quantity. | Another quantity is added. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-010**<br>Confirm again<br>_Repeat_ | API | `supervisor` | `POST /farms/{farmId}/procurement/receipts/{receiptId}/confirm` again. | Stock does not rise again. | Stock rises twice. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-011**<br>Operator confirms<br>_Refusal_ | API | `field_operator` | The same call as operator on an open delivery. | The answer is `403`. | The delivery is confirmed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-012**<br>Missing price<br>_Blank vs zero_ | Web | `manager` | Open a line without a price. | The price shows `—`. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-013**<br>Operator sees no prices<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/procurement/orders`. | No price is returned. | A price is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-55-014**<br>Few orders<br>_Blank vs zero_ | Web | `supervisor` | Open the scorecard of a supplier with fewer than three orders. | It reads "Not enough data". | A score is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-56"></a>

#### BA-56: Plan the season's inputs

- **Surface:** Web
- **Roles:** `supervisor`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Inventory → 90-Day Forecast (MRP)**: switch 30, 90 and 180 days.
  2. Map a fertilizer without a sack weight.
  3. Hold a lot and reload.
  4. Compare cost as supervisor and manager; export CSV.
- **The story fails if:** Unlinked demand shows 0, or held stock is counted.
- **Story result (10 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-56-001**<br>30 days<br>_Positive_ | Web | `supervisor` | **Inventory → 90-Day Forecast (MRP)**: choose 30 days. | The demand covers 30 days. | The figures do not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-002**<br>180 days<br>_Positive_ | Web | `supervisor` | Choose 180 days. | The demand covers 180 days. | The figures do not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-003**<br>No sack weight<br>_Blank vs zero_ | Web | `manager` | Map a fertilizer without a sack weight. | Sacks show `—`. | Sacks show 0 or a guess. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-004**<br>Unlinked demand<br>_Blank vs zero_ | Web | `supervisor` | Look at a need without a stock item. | The need is listed as not linked. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-005**<br>Held stock<br>_Refusal_ | Web | `supervisor` | Hold a lot and reload. | Available stock falls by that lot. | Held stock still counts. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-006**<br>Manager sees cost<br>_Positive_ | Web | `manager` | Look at the cost. | The cost is shown. | The cost is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-007**<br>Supervisor sees no cost<br>_Refusal_ | Web | `supervisor` | Look at the cost. | No amount is shown. | An amount is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-008**<br>Operator opens the forecast<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/inventory/mrp-forecast`. | The answer is `403`. | The forecast is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-009**<br>Export<br>_Positive_ | Web | `supervisor` | Export CSV. | The file matches the page. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-56-010**<br>Plan only<br>_Refusal_ | Web | `supervisor` | Look at orders and stock afterwards. | No order and no movement was created. | Either was created. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-57"></a>

#### BA-57: Gate and visitor log

- **Surface:** Mobile (Real Phone), Web
- **Roles:** `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Phone, offline: **Gate check-in** with a scanned pass, then with only a plate.
  2. Scan a pass for another farm.
  3. Save with neither name nor plate.
  4. Web: **Gate log**, **Check out** twice; filter and export.
- **The story fails if:** An entry can be edited, or a scan marks the disinfection as done.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-57-001**<br>Check in with a pass<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Offline, **Gate check-in** with a scanned pass; sync. | The arrival is on the web. | The arrival is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-002**<br>Check in with a plate<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Offline, save only a plate; sync. | The arrival is on the web. | It is refused or missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-003**<br>Arrivals once<br>_Repeat_ | Web | `field_operator` | Count both arrivals in **Gate log**. | Each is listed once. | One is duplicated. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-004**<br>Scan does not confirm disinfection<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Scan a pass and look at the wheel-dip switch. | The switch is not set. | The scan sets it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-005**<br>Foreign pass<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Scan a pass of another farm. | Nothing is filled in. | Data of the other farm appears. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-006**<br>No name and no plate<br>_Refusal_ | Mobile (Real Phone) | `field_operator` | Save with both empty. | The save is refused. | The entry is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-007**<br>Check out<br>_Positive_ | Web | `field_operator` | **Gate log**: **Check out**. | The time out is shown. | The time is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-008**<br>Check out twice<br>_Repeat_ | API | `field_operator` | `POST /farms/{farmId}/health/gate-logs/{logId}/check-out` again. | The answer is `409`. | The time out changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-009**<br>Entries cannot be edited<br>_Unchangeable_ | Web | `field_operator` | Look for an edit action on an entry. | There is none. | The entry can be edited. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-010**<br>Filter and export<br>_Positive_ | Web | `field_operator` | Filter and export. | The file holds the filtered entries. | Entries are missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-011**<br>Vet opens the gate log<br>_Refusal_ | Web | `vet` | Type `#/gatelog`. | The page does not open. | Visitors are shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-57-012**<br>Agronomist opens the gate log<br>_Refusal_ | Web | `agronomist` | Type `#/gatelog`. | The page does not open. | Visitors are shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-58"></a>

#### BA-58: Holds, passports and labels

- **Surface:** Web, Mobile
- **Roles:** `supervisor`, `manager`, `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Labels**: print sheets for zones, pens and equipment.
  2. Open `#/passport/{type}/{id}` for block, zone, animal, herd and pond.
  3. **Compliance**: compare with the holds from BA-11, BA-15 and BA-23; export CSV.
  4. Open a passport as operator.
- **The story fails if:** A hold is missing on one page, or cost is visible to an operator.
- **Story result (16 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-58-001**<br>Zone labels<br>_Positive_ | Web | `supervisor` | **Labels**: print zone labels at the chosen size and scan one. | The right zone opens. | It does not scan, or another opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-002**<br>Pen labels<br>_Positive_ | Web | `supervisor` | Print pen labels and scan one. | The right pen opens. | It does not scan, or another opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-003**<br>Equipment labels<br>_Positive_ | Web | `supervisor` | Print equipment labels and scan one. | The right machine opens. | It does not scan, or another opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-004**<br>Block passport<br>_Positive_ | Web | `supervisor` | Open `#/passport/block/{id}`. | The block's passport opens. | It fails or shows another block. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-005**<br>Zone passport<br>_Positive_ | Web | `supervisor` | Open `#/passport/zone/{id}`. | The zone's passport opens. | It fails or shows another zone. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-006**<br>Animal passport<br>_Positive_ | Web | `supervisor` | Open `#/passport/animal/{id}`. | The animal's passport opens. | It fails or shows another animal. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-007**<br>Herd passport<br>_Positive_ | Web | `supervisor` | Open `#/passport/herd/{id}`. | The herd's passport opens. | It fails or shows another herd. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-008**<br>Pond passport<br>_Positive_ | Web | `supervisor` | Open a pond passport. | The pond's passport opens. | It fails or shows another pond. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-009**<br>Spray hold<br>_Positive_ | Web | `supervisor` | Compare **Compliance** with the zone passport for BA-11. | Both show the hold. | One page lacks it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-010**<br>Animal hold<br>_Positive_ | Web | `supervisor` | Compare **Compliance** with the animal passport for BA-15. | Both show the withdrawal. | One page lacks it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-011**<br>Pond hold<br>_Positive_ | Web | `supervisor` | Compare **Compliance** with the pond passport for BA-23. | Both show the hold. | One page lacks it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-012**<br>Export<br>_Positive_ | Web | `supervisor` | **Compliance**: export CSV. | The file lists the same holds. | A hold is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-013**<br>Manager sees cost<br>_Positive_ | Web | `manager` | Open a passport. | The cost is shown. | The cost is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-014**<br>Supervisor sees no cost<br>_Refusal_ | Web | `supervisor` | Open the same passport. | No cost is shown. | An amount is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-015**<br>Operator sees no cost<br>_Refusal_ | Web | `field_operator` | Open the same passport. | No cost is shown. | An amount is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-58-016**<br>Too few points<br>_Blank vs zero_ | Web | `supervisor` | Open a passport whose curve has one point. | The curve shows `—`. | A line or 0 is drawn. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-59"></a>

#### BA-59: Close a cycle and learn from it

- **Surface:** Web
- **Roles:** `supervisor`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Save targets for a pond, a crop and a flock.
  2. Harvest or close each.
  3. Close a flock with animals left.
  4. **Profiles**: copy a template, publish a version, review past cycles and a calibration proposal.
  5. **Settings**: correct a configuration on the same start date.
- **The story fails if:** A scorecard changes silently, a proposal publishes itself, or an old run changes.
- **Story result (16 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-59-001**<br>Pond targets<br>_Positive_ | Web | `supervisor` | Save targets for a pond. | The targets are shown on the pond. | A target is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-002**<br>Crop targets<br>_Positive_ | Web | `supervisor` | Save targets for a crop. | The targets are shown on the crop. | A target is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-003**<br>Flock targets<br>_Positive_ | Web | `supervisor` | Save targets for a flock. | The targets are shown on the flock. | A target is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-004**<br>Pond scorecard<br>_Positive_ | Web | `supervisor` | Harvest the pond completely. | A scorecard compares plan and result. | There is no scorecard. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-005**<br>Crop scorecard<br>_Positive_ | Web | `supervisor` | Close the crop. | A scorecard compares plan and result. | There is no scorecard. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-006**<br>Flock scorecard<br>_Positive_ | Web | `supervisor` | Close an empty flock. | A scorecard compares plan and result. | There is no scorecard. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-007**<br>Flock with animals<br>_Refusal_ | Web | `supervisor` | Close a flock with animals left. | The close is refused. | The flock is closed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-008**<br>Empty figure<br>_Blank vs zero_ | Web | `supervisor` | Look at a figure without data. | It shows `—` and a reason. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-009**<br>Scorecard is permanent<br>_Unchangeable_ | Database (RLS) | QA lead | Try `UPDATE` on `cycle_scorecards`. | The database refuses it. | A row changes. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-010**<br>Operator closes a crop<br>_Refusal_ | API | `field_operator` | `POST /farms/{farmId}/crop-batches/{batchId}/close`. | The answer is `403`. | The crop is closed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-011**<br>Copy a template<br>_Positive_ | Web | `manager` | **Profiles**: copy a template. | The copy is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-012**<br>Publish a version<br>_Positive_ | Web | `manager` | Publish a new version of the copy. | The new version is listed. | It is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-013**<br>New version changes nothing running<br>_Unchangeable_ | Web | `manager` | Look at a herd or crop on the old version. | It is still on the old version. | It moved by itself. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-014**<br>Proposal waits<br>_Refusal_ | Web | `manager` | Open a calibration proposal. | It is not published without approval. | It publishes itself. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-015**<br>Correct a configuration<br>_Positive_ | Web | `manager` | **Settings**: save a correction on the same start date. | The correction is in force. | The old value is used. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-59-016**<br>Old run keeps its value<br>_Unchangeable_ | Web | `manager` | Open a run made before the correction. | It still shows the old value. | The run changed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-60"></a>

#### BA-60: Budget, margin and company view

- **Surface:** Web
- **Roles:** `manager`, `owner`; `supervisor` refused
- **Preconditions:** RLS, Seed; two farms with data
- **Story flow:**
  1. **Finance**: add budget, expense and income; check **Margin**.
  2. **Company**: compare farms and try **What-If Planning**.
  3. **Zone comparison**: switch the trend and export CSV.
  4. Call the finance routes as supervisor.
- **The story fails if:** Money reaches a supervisor, or a what-if value is saved.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-60-001**<br>Margin<br>_Positive_ | Web | `manager` | **Finance**: add budget, expense and income; open **Margin**. | The totals match the entries. | A total differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-002**<br>Company comparison<br>_Positive_ | Web | `manager` | **Company**: compare two farms. | Each figure matches its farm. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-003**<br>Owner comparison<br>_Positive_ | Web | `owner` | **Company**: open the same comparison. | Both farms are listed. | A farm is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-004**<br>What-if stores nothing<br>_Refusal_ | Web | `manager` | **What-If Planning**: change a value, leave and return to **Finance**. | The stored figures are unchanged. | A what-if value is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-005**<br>Farm without mapped area<br>_Blank vs zero_ | Web | `manager` | Look at alerts per 100 ha. | It shows `—`. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-006**<br>Trend<br>_Positive_ | Web | `supervisor` | **Zone comparison**: switch the trend. | The chart follows the choice. | The chart does not change. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-007**<br>Export<br>_Positive_ | Web | `supervisor` | **Zone comparison**: export CSV. | The file matches the page. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-008**<br>Supervisor reads expenses<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/finance/expenses`. | The answer is `403`. | Any amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-009**<br>Supervisor reads the margin<br>_Refusal_ | API | `supervisor` | `GET /farms/{farmId}/finance/margin`. | The answer is `403`. | Any amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-010**<br>Operator reads the margin<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/finance/margin`. | The answer is `403`. | Any amount is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-011**<br>Supervisor opens Company<br>_Refusal_ | Web | `supervisor` | Type `#/company`. | The page does not open. | Figures are shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-60-012**<br>Farm comparison on the phone<br>_Positive_ | Mobile | `manager` | Compare the phone's farm comparison with the web. | The figures are the same. | A figure differs. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-61"></a>

#### BA-61: Map files, terrain and satellite

- **Surface:** Web
- **Roles:** `manager`, `supervisor`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. **Map**: import GeoJSON, KML, Shapefile zip and GeoPackage.
  2. Import a self-crossing shape.
  3. Edit a zone and view its history; export each format.
  4. Open terrain, satellite and digital twin for a cloudy date.
- **The story fails if:** A bad shape is saved, or a cloudy zone shows 0.
- **Story result (12 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-61-001**<br>GeoJSON<br>_Positive_ | Web | `manager` | **Map**: import a GeoJSON file. | A preview comes before saving. | It saves without a preview, or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-002**<br>KML<br>_Positive_ | Web | `manager` | Import a KML file. | A preview comes before saving. | It saves without a preview, or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-003**<br>Shapefile<br>_Positive_ | Web | `manager` | Import a Shapefile zip. | A preview comes before saving. | It saves without a preview, or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-004**<br>GeoPackage<br>_Positive_ | Web | `manager` | Import a GeoPackage file. | A preview comes before saving. | It saves without a preview, or fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-005**<br>Self-crossing shape<br>_Refusal_ | Web | `manager` | Import a self-crossing shape. | The shape is refused. | The shape is saved. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-006**<br>Supervisor imports<br>_Refusal_ | API | `supervisor` | `POST /farms/{farmId}/gis/imports`. | The answer is `403`. | The import is stored. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-007**<br>Shape history<br>_Unchangeable_ | Web | `manager` | Edit a zone and view its history. | The old shape is still listed. | The old shape is gone. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-008**<br>Export<br>_Positive_ | Web | `supervisor` | Export each offered format and open it. | The shapes match the map. | A format fails or a shape is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-009**<br>Operator exports<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/gis/export`. | The answer is `403`. | A file is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-010**<br>Terrain<br>_Positive_ | Web | `supervisor` | Open terrain. | The layer and its figures are shown. | The layer fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-011**<br>Cloudy date<br>_Blank vs zero_ | Web | `supervisor` | Open satellite for a cloudy date. | The zone shows `—`. | The zone shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-61-012**<br>Digital twin with missing data<br>_Blank vs zero_ | Web | `supervisor` | Open the digital twin for the same date. | Missing values show `—`. | They show 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-62"></a>

#### BA-62: Offline map, guides and drills

- **Surface:** Mobile (Real Phone)
- **Roles:** `field_operator`; `supervisor` for readiness
- **Preconditions:** RLS; map packs configured
- **Story flow:**
  1. **Map**: download the **Offline map**, then use Airplane Mode.
  2. Open **Care guide**, visual guides and the spray mixing helper with blank input.
  3. Finish a field drill; turn on badge sharing, then off.
  4. Web: **Work → Readiness**.
- **The story fails if:** A dose is guessed, or an unshared person's result is visible. **Do not release offline maps until their licence is confirmed.** Mark BLOCKED if not configured.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-62-001**<br>Offline map<br>_Positive_ | Mobile (Real Phone) | `field_operator`; map pack configured | **Map**: download the **Offline map**; Airplane Mode on. | Shapes, pins and your position are shown. | The map is empty. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-002**<br>Care guide offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Open **Care guide** offline. | The guide opens. | The guide is unavailable. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-003**<br>Visual guides offline<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Open the visual guides offline. | The pictures are shown. | Pictures are missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-004**<br>Blank mixing input<br>_Blank vs zero_ | Mobile (Real Phone) | `field_operator` | Open the spray mixing helper and leave an input blank. | No dose is shown. | A dose is guessed. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-005**<br>Finish a drill<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Finish a field drill. | The badge is shown. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-006**<br>Unshared badge<br>_Refusal_ | Web | `supervisor` | **Work → Readiness** before sharing is on. | The worker's result is not shown. | The result is visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-007**<br>Shared badge<br>_Positive_ | Web | `supervisor` | The worker turns on badge sharing; reload **Readiness**. | The badge is shown. | The badge is missing. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-008**<br>Sharing turned off<br>_Refusal_ | Web | `supervisor` | The worker turns sharing off; reload **Readiness**. | The badge is gone. | The badge stays visible. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-62-009**<br>Operator reads readiness<br>_Refusal_ | API | `field_operator` | `GET /farms/{farmId}/field-drills/readiness`. | The answer is `403`. | Results are returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

### Section L — Release readiness and the `bumi_api` role

<a id="ba-63"></a>

#### BA-63: A closed app does not lose typing

- **Surface:** Mobile (Real Phone)
- **Roles:** `field_operator`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Half-fill a reading, a feeding and a report; force-close the app each time.
  2. Take a report photo with "Don't keep activities" switched on.
  3. Reopen each form.
  4. Sign out and in as another user.
- **The story fails if:** Typing or a photo is lost, or a draft is shown to someone else.
- **Story result (7 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-63-001**<br>Reading draft<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Half-fill a reading; force-close the app; reopen the form. | **Draft restored · Clear** appears with the same values. | Typing is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-002**<br>Feeding draft<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Repeat with a feeding. | **Draft restored · Clear** appears with the same values. | Typing is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-003**<br>Report draft<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Repeat with a report. | **Draft restored · Clear** appears with the same values. | Typing is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-004**<br>Blank fields stay blank<br>_Blank vs zero_ | Mobile (Real Phone) | `field_operator` | Look at a field left blank in a restored draft. | The field is blank. | It shows 0. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-005**<br>Clear a draft<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Tap **Clear**. | The form is empty. | Old values stay. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-006**<br>Photo returns<br>_Positive_ | Mobile (Real Phone) | `field_operator`; "Don't keep activities" on | Take a report photo. | The photo is in its form. | The photo is lost. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-63-007**<br>Another user<br>_Refusal_ | Mobile (Real Phone) | `field_operator` (Worker B) | Worker A signs out; Worker B opens the same forms. | No draft is shown. | A draft of Worker A is shown. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-64"></a>

#### BA-64: Small screens, large text, outdoors

- **Surface:** Web, Mobile (Real Phone)
- **Roles:** `field_operator`, `manager`
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Web at 375 px wide and at 200 % text size: open every view.
  2. Use one form and one dialog with the keyboard only.
  3. Phone: largest system text, both languages, in sunlight.
  4. Stop the backend, then use the web.
- **The story fails if:** Text is cut off, a button cannot be reached, or the page goes blank.
- **Story result (9 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-64-001**<br>Narrow web<br>_Positive_ | Web | `manager` | Open every view at 375 px wide. | No page scrolls sideways. | A page scrolls sideways. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-002**<br>Tables on a narrow screen<br>_Positive_ | Web | `manager` | Open a table at 375 px wide. | The rows become cards. | Columns are cut off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-003**<br>Large web text<br>_Positive_ | Web | `manager` | Open every view at 200 % text size. | No text is cut off. | Text is cut off. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-004**<br>Form by keyboard<br>_Positive_ | Web | `manager` | Fill and save one form with the keyboard only. | The form is saved. | A field or button cannot be reached. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-005**<br>Dialog by keyboard<br>_Positive_ | Web | `manager` | Open one dialog and press Tab repeatedly. | Focus stays inside the dialog. | Focus leaves it. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-006**<br>Large phone text, English<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Largest system text; open every main screen. | Every button can be reached. | A button is off the screen. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-007**<br>Large phone text, Indonesian<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Repeat in Indonesian. | Every button can be reached. | A button is off the screen. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-008**<br>Sunlight<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Read My Work and one form in direct sun. | All text is readable. | Text cannot be read. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-64-009**<br>Server stopped<br>_Refusal_ | Web | `field_operator` | Stop the backend and use the web. | A clear message and a retry are shown. | The page goes blank. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-65"></a>

#### BA-65: Every view and write under `bumi_api`

- **Surface:** Web, Mobile, API
- **Roles:** All 6 roles
- **Preconditions:** RLS, Seed
- **Story flow:**
  1. Open every view of section 4.1 as each entitled role.
  2. Use the edit, retire and delete buttons beside each form.
  3. Save organization-wide records: a **Profiles** copy, a **Settings** value, a **Team** invite, an inventory item.
  4. Upload a map file and register a device as manager.
  5. Complete one full phone sync.
- **The story fails if:** Any permitted action fails only under this role, or works only with the setting blank.
- **Story result (17 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-65-001**<br>Owner views<br>_Positive_ | Web | `owner` | Open every view of section 4.1. | Every view loads. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-002**<br>Manager views<br>_Positive_ | Web | `manager` | Open every view the manager is entitled to. | Every view loads. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-003**<br>Supervisor views<br>_Positive_ | Web | `supervisor` | Open every view the supervisor is entitled to. | Every view loads. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-004**<br>Operator views<br>_Positive_ | Web | `field_operator` | Open every view the operator is entitled to. | Every view loads. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-005**<br>Vet views<br>_Positive_ | Web | `vet` | Open Livestock and Field guide. | Both views load. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-006**<br>Agronomist views<br>_Positive_ | Web | `agronomist` | Open Zones, Zone comparison, Sensors, Crops and Field guide. | All five views load. | A view fails with a permission error. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-007**<br>Edit buttons<br>_Positive_ | Web | `manager` | Use the edit button beside each form. | Every edit is saved. | An edit fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-008**<br>Retire buttons<br>_Positive_ | Web | `manager` | Use the retire button beside each form. | Every retire is saved. | A retire fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-009**<br>Delete buttons<br>_Positive_ | Web | `manager` | Use the delete button where one is offered. | Every delete works. | A delete fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-010**<br>Profile copy<br>_Positive_ | Web | `manager` | Copy a template in **Profiles**. | The copy is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-011**<br>Settings value<br>_Positive_ | Web | `manager` | Save a value in **Settings**. | The value is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-012**<br>Team invite<br>_Positive_ | Web | `owner` | Send an invite in **Team**. | The invite is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-013**<br>Inventory item<br>_Positive_ | Web | `supervisor` | Add an item in **Inventory**. | The item is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-014**<br>Map file<br>_Positive_ | Web | `manager` | Upload a map file. | The file is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-015**<br>Device<br>_Positive_ | Web | `manager` | Register a device. | The device is stored. | It fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-016**<br>Phone sync<br>_Positive_ | Mobile | `field_operator` | Complete one full sync. | Every item is sent and every list is refreshed. | An item fails only under `bumi_api`. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-65-017**<br>Backend log is clean<br>_Refusal_ | API | QA lead | Search the log for "permission denied" and row-level security errors. | There is none for a permitted action. | One is found. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

<a id="ba-66"></a>

#### BA-66: Ready to run in production

- **Surface:** API, operations
- **Roles:** QA / Technical Lead, `owner`
- **Preconditions:** Staging, without seeds
- **Story flow:**
  1. Run the backup and restore drill.
  2. Install a signed release build on a phone.
  3. Check `/actuator/health`; cause one error and find its reference in the log.
  4. Confirm demo farms, API docs and the bootstrap key are off.
  5. List placeholder parameters with their expert sign-off.
- **The story fails if:** Demo data is present, a restore fails, or thresholds go live without an expert or a written waiver.
- **Story result (11 sub-cases):** [ ] PASS / [ ] FAIL / [ ] BLOCKED

| ID & check | Surface | Role & state | Exact steps & edge input | Expected result | Fail criteria | Status, tester, date & evidence |
|---|---|---|---|---|---|---|
| **BA-66-001**<br>Backup and restore<br>_Positive_ | Operations | QA / Technical Lead | Run the backup and restore drill. | The restored data matches. | Data is missing, or the restore fails. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-002**<br>Signed build<br>_Positive_ | Mobile (Real Phone) | `field_operator` | Install a signed release build, sign in and sync. | The sync completes. | The build does not install, sign in or sync. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-003**<br>Health check<br>_Positive_ | API | QA / Technical Lead | Call `/actuator/health`. | The service reports that it is up. | It reports down or does not answer. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-004**<br>Error reference<br>_Positive_ | API | QA / Technical Lead | Cause one error and search the log for its reference. | The log entry is found. | The error cannot be traced. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-005**<br>No demo farms<br>_Refusal_ | Database (RLS) | QA / Technical Lead | Look for demo farms. | There are none. | One is present. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-006**<br>No demo accounts<br>_Refusal_ | Database (RLS) | QA / Technical Lead | Look for `@bumi.test` accounts. | There are none. | One is present. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-007**<br>No public device keys<br>_Refusal_ | Database (RLS) | QA / Technical Lead | Look for the device keys published in the seeds. | There are none. | One is present. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-008**<br>API description off<br>_Refusal_ | API | QA / Technical Lead | Open `/v3/api-docs`. | It is unavailable. | It opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-009**<br>API docs page off<br>_Refusal_ | API | QA / Technical Lead | Open `/swagger-ui.html`. | It is unavailable. | It opens. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-010**<br>Bootstrap key off<br>_Refusal_ | API | QA / Technical Lead | Call `POST /api/v1/admin/bootstrap/setup-codes`. | The call is refused. | A setup code is returned. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |
| **BA-66-011**<br>Placeholder parameters<br>_Positive_ | Operations | `owner` | List every placeholder parameter with its expert sign-off. | Each one is signed or accepted in writing. | One is live without an expert or a waiver. | [ ] PASS<br>[ ] FAIL<br>[ ] BLOCKED<br>Tester:<br>Date:<br>Evidence / screenshot: |

## 3. Known gaps found while writing this matrix

None is open.

Three other parts exist in the phone code without a screen and are therefore not tested: glove mode, the repeat-last-entry button and voice notes.

The baseline wording was adjusted in these places:

- <a id="note-ba-02"></a>**BA-02:** the API answers `403` for reads as well as writes. "0 rows" applies to the direct database query.
- <a id="note-ba-04"></a>**BA-04:** an organization manager may open every farm of that organization, so the test needs a second organization.
- <a id="note-ba-23"></a>**BA-23:** the refusal code is `LOT_IN_USE`.
- <a id="note-ba-25"></a>**BA-25:** the phone has no "Held" or "Refused" label. Such records are under **Conflicts & Needs Review**.

## 4. Coverage

### 4.1 Web views (all 39)

| Group | View → scenarios |
|---|---|
| Today | `Dashboard` BA-48 · `Alerts` BA-27 · `Losses` BA-27 · `Morning` BA-48 · `Calendar` BA-48 |
| Land & water | `Zones` BA-06, 07, 35 · `Compare` BA-60 · `Irrigation` BA-08 · `Map` BA-09, 10, 61 · `Sensors` BA-10, 42, 43 · `WatchStation` BA-01, 42 · `Actuation` BA-01, 42 · `Fire` BA-10 |
| Crops | `Crops` BA-12, 36 · `Palm` BA-13 · `Harvest` BA-13, 31, 39 · `Fertilizer` BA-14, 41 |
| Animals | `Livestock` BA-15 to 20, 37, 52, 53 · `Aquaculture` BA-21 to 23, 38 |
| Work & stock | `Work` BA-49 to 51 · `Reports` BA-49 · `Inventory` BA-28, 55, 56 · `Lots` BA-23, 29 · `Bioconversion` BA-54 · `PostProd` BA-29 · `Commerce` BA-30 · `Finance` BA-40, 60 |
| Company | `Company` BA-60 · `Team` BA-02 · `Modules` BA-32 · `Settings` BA-27, 59 · `Profiles` BA-59 · `AuditLog` BA-33 · `Compliance` BA-23, 58 · `GateLog` BA-57 · `Setup` BA-11, 31, 47 · `Devices` BA-42, 43 · `Labels` BA-58 · `Help` BA-01 |

### 4.2 Phone areas

| Area | Scenarios |
|---|---|
| Sign-in, Shift PIN, profile, farm compare | BA-05, 46, 60 (compare the phone's farm comparison with the web) |
| My Work, weather, briefing, sync sheet | BA-24, 25, 48 |
| Map, offline map, alerts | BA-10, 27, 62 |
| Scan, NFC, asset passport, gate | BA-15, 17, 26, 57 |
| Readings, irrigation, spray, harvest, palm, truck load, ticket | BA-06, 08, 11, 13, 25 |
| Feeding, health, births and deaths, vaccination, trips, manure, biogas | BA-15, 18, 27, 52, 53 |
| Aquaculture | BA-21, 22 |
| Tasks, work orders, reports, contractor jobs, equipment, backup power | BA-49, 50, 51 |
| Stock use, receive delivery, count stock | BA-28, 55 |
| Supervisor Tools: work order, soil test, line and power limits, material request, internal transfer | BA-49, 65 |
| Sensors, device health, fire, care guide, drills | BA-10, 43, 62 |

### 4.3 Modules and roles

| Module switch | Scenarios |
|---|---|
| `crop_plantation` | BA-11 to 13, 35, 36, 39 |
| `horticulture_hydroponics` | BA-36 |
| `livestock` | BA-15 to 20, 32, 37, 52, 53 |
| `aquaculture` | BA-21 to 23, 32, 38 |
| `field_ops` | BA-10, 49 to 51 |
| `inventory` | BA-14, 18, 28, 55, 56 |
| `post_production` | BA-29 |
| `commerce_b2b` | BA-23, 30 |
| `ag_business` | BA-31, 40, 60 |
| `water_iot` | BA-10, 42 to 45 |
| `health_biosecurity` | BA-12, 57 |
| `bioconversion_substrate` (the twelfth switch, added after the original 11) | BA-54 |

Every role is used: `owner` BA-01, 02, 32 · `manager` BA-04, 30, 60 · `supervisor` BA-08, 27 · `field_operator` BA-06, 24 · `vet` BA-02, 16, 17, 20 · `agronomist` BA-02, 12 · expired specialist BA-02.

## 5. Sign-off

### 5.1 Release gate

Production rollout **and** the change of the default in `backend/src/main/resources/application.yml` from `db-rls-role: ${BUMI_DB_RLS_ROLE:}` to `db-rls-role: ${BUMI_DB_RLS_ROLE:bumi_api}` are both blocked until all of these are true:

- [ ] `BA-01` to `BA-66` were run on one build with `BUMI_DB_RLS_ROLE=bumi_api`, and the evidence is stored.
- [ ] No row is FAIL, except a gap from section 3 that the owner accepted in writing.
- [ ] `BA-02`, `BA-03`, `BA-04`, `BA-05` (queue isolation), `BA-11`, `BA-19`, `BA-23`, `BA-24` and `BA-65` are PASS. These cannot be waived.
- [ ] Every BLOCKED row has a reason, an owner and a date, or its feature stays switched off in production.
- [ ] The open points in `about_project.md` §3.1 and §3.2 are closed or accepted.

After changing the default, repeat `BA-04`, `BA-24` and `BA-65` with the variable unset. To undo the change, set the variable to an empty value and restart the backend. PowerShell cannot hold an empty variable, so there start the backend with `--bumi.security.db-rls-role=` instead.

### 5.2 Approval

Build commit: ____________________  Environment: ____________________  Run dates: ____________________

| Level | Total | PASS | FAIL | BLOCKED |
|---|---|---|---|---|
| Parent stories (`BA-XX`) | 66 | | | |
| Sub-cases (`BA-XX-NNN`) | 734 | | | |
| Of which marked [KNOWN GAP] | 0 | | | |

| Role | Name | Production rollout | `bumi_api` default | Signature | Date | Accepted gaps or conditions |
|---|---|---|---|---|---|---|
| Owner | | [ ] Approve / [ ] Reject | [ ] Approve / [ ] Reject | | | |
| Manager / Ops Lead | | [ ] Approve / [ ] Reject | [ ] Approve / [ ] Reject | | | |
| QA / Technical Lead | | [ ] Approve / [ ] Reject | [ ] Approve / [ ] Reject | | | |

All three must approve. One rejection stops both the rollout and the default change.
