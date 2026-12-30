# Mobile Maps, Media and Reports Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** slice 1 (tasks 1 and 2) is merged into `main`. Slice 2 (tasks 3 and 4) is merged into `main`. Slice 5 (tasks 8 to 10) is built on `feat/offline-map-packs` and was checked on an Android phone with a local test file, not against a running server. Slices 3 and 4 are on their own branches.

**Goal:** Let field crews see the map, photos and past reports without a connection, and add the missing small phone screens.

**Architecture:** Five slices, each on its own branch and shippable alone. Slices 1 to 4 are phone-only and use existing endpoints. Slice 5 adds two read endpoints that cut a per-farm map file from a self-hosted OpenStreetMap extract.

**Tech Stack:** Flutter + Riverpod, `maplibre_gl` 0.28.1, sqflite, Spring Boot, the `pmtiles` command-line tool (slice 5).

**Spec:** [2026-12-30-mobile-maps-media-reports-design.md](../specs/2026-12-30-mobile-maps-media-reports-design.md)

## What the code shows

- Farm shapes are already saved on the phone (`cached_docs`, kind `map`). The offline basemap is only a plain background colour.
- `GET /farms/{farmId}/field-reports` already returns answers and photo references. The phone never calls it.
- `GET /report-templates` returns only the newest version of each form. Older reports need `?all=true` to find their labels.
- The server sends photo references on work orders, but the phone's `WorkOrder` model drops them.
- `trip_detail_screen.dart` already downloads, saves and zooms photos. Slice 1 moves that code to a shared place.
- Alerts and work orders carry a `zoneId` and no coordinates.
- `GET /farms/{farmId}/devices/health` and `GET /farms/benchmark` exist and have no phone screen.
- `SpatialQueryDao.farmBbox(farmId)` already returns the farm's outer bounds.
- The plugin's changelog says local glyph files must be copied to disk and referenced with `file://`. No source we found gives the URL form for a local `.pmtiles` file, so Task 8 proves it first.

## Global Constraints

- Every user-facing string goes in `mobile/lib/l10n/app_en.arb` and `app_id.arb` with full key parity. Run `flutter gen-l10n` after changing them.
- Missing values show `—`; they are never turned into 0.
- Touch targets are at least 48dp. No overflow at text scale 1.5 on a 360×640 screen, in either language.
- A 403 clears the saved copy; any other failure keeps it. This matches `SensorsRepository.load`.
- Anything downloaded is removed by `LocalDatabase.clearCaches()`.
- No database migration on the server. The phone's `schemaVersion` stays 5.
- Phone tests: `flutter test <file>` in `mobile/`. Server tests: `mvn test -Dtest=<Class>` in `backend/`; API tests also need `BUMI_IT_DB_URL`, `BUMI_IT_DB_USER` and `BUMI_IT_DB_PASSWORD`.
- When a slice ships, describe it in Part 2 of `about_project.md`, remove that part from the §4.2 item, and update this plan's row in `README.md`.

## Review Focus

1. The user switches farm while a request or download is running: the result must not appear under the other farm (Tasks 2, 5, 10).
2. A form was changed after a report was sent: the old labels still show (Task 2).
3. A zone is L-shaped or ring-shaped: its pin still falls inside it (Task 3).
4. The connection drops or storage fills up during a map download: the previous pack still works (Task 10).
5. A saved photo file is empty or damaged: it is fetched again, not shown as broken forever (Task 1).

## Before starting

`feat/post-harvest-coach` has uncommitted changes in `app_en.arb`, `app_id.arb`, `profile_screen.dart` and `typography_contrast_test.dart`. Commit and merge that work first, then branch each slice from `main`.

---

## Slice 1: photos and reports (`feat/mobile-photos-reports`)

### Task 1: Shared photo cache and full-screen viewer

**Files:**
- Create: `mobile/lib/core/media/attachment_cache.dart`, `mobile/lib/core/widgets/photo_viewer.dart`
- Modify: `mobile/lib/core/db/local_database.dart` (`clearCaches`), `mobile/lib/features/ops/trip_detail_screen.dart`, `mobile/lib/features/work/work_models.dart`, `mobile/lib/features/work/work_order_screen.dart`, `mobile/lib/features/work/report_screen.dart`, `mobile/lib/features/fire/stop_form.dart`, both `.arb` files
- Test: `mobile/test/photo_viewer_test.dart`, `mobile/test/local_database_wipe_test.dart`

**Interfaces:**
- Produces:

```dart
class AttachmentCache {
  AttachmentCache({
    required Future<Directory> Function() directory,
    required Future<List<int>> Function(String farmId, String id) download,
  });
  Future<File> get(String farmId, String id); // throws DioException when it cannot fetch
}
final attachmentCacheProvider = Provider<AttachmentCache>(...);

sealed class PhotoSource {}
class LocalPhoto extends PhotoSource { LocalPhoto(this.path); final String path; }
class RemotePhoto extends PhotoSource { RemotePhoto(this.farmId, this.id); final String farmId, id; }

Future<void> openPhotoViewer(BuildContext context, List<PhotoSource> photos, {int initial = 0});
class PhotoThumb extends StatelessWidget { const PhotoThumb({super.key, required this.photos, required this.index}); }

class AttachmentRef { final String id, fileName; } // in work_models.dart
// WorkOrder gains: final List<AttachmentRef> photos (JSON key 'attachments', default const [])
```

- [ ] **Step 1: Write the failing cache tests** in `photo_viewer_test.dart`, using a temporary directory:
  - `downloads once, then reads the saved file`: two `get` calls, `download` called once.
  - `an empty saved file is fetched again`: create a 0-byte file first; `get` returns the downloaded bytes.
  - `a failed download leaves no file`: `download` throws; the directory is empty afterwards.
- [ ] **Step 2: Run** `flutter test test/photo_viewer_test.dart`. Expected: compile error, `AttachmentCache` not found.
- [ ] **Step 3: Implement `AttachmentCache`.** Write to `<id>.part`, then rename to `<id>`. Folder: `attachment_cache` beside the database file.
- [ ] **Step 4: Write the failing viewer tests:**
  - `tapping a thumbnail opens the viewer at that photo`: three `LocalPhoto`s, tap the second; `find.text('2 / 3')` finds one widget.
  - `an unavailable server photo says so`: `download` throws a connection error; `find.text(l10n.photoConnectOnce)` finds one widget.
  - `the close button is at least 48 by 48`.
- [ ] **Step 5: Implement the viewer** as a full-screen route: `PageView` of `InteractiveViewer(minScale: 1, maxScale: 5)`, black background. Disable page swiping while the scale is above 1. Decode thumbnails with `cacheWidth: 264`.

  | Key | EN | ID |
  |---|---|---|
  | `photoConnectOnce` | Connect once to see this photo. | Sambungkan sekali untuk melihat foto ini. |
  | `photoOpen` | Open photo {number} | Buka foto {number} |
  | `photoSent` | Photos | Foto |

- [ ] **Step 6: Write a failing wipe test** in `local_database_wipe_test.dart`: `clearCaches removes attachment_cache and the old trip_photos folder`. Implement it by deleting both folders.
- [ ] **Step 7: Write a failing model test** `WorkOrder keeps server photos through JSON`: parse `attachments: [{'id': 'a1', 'fileName': 'x.jpg'}]`, then `toJson` and parse again; `photos.single.id == 'a1'`. Implement it. `copyWith` must keep `photos`.
- [ ] **Step 8: Use the shared parts.** Trip papers call `openPhotoViewer`. The three existing thumbnail strips use `PhotoThumb`. The work order screen shows server photos under `photoSent`.
- [ ] **Step 9: Run** `flutter test` and `flutter analyze`. Expected: all pass, no issues.
- [ ] **Step 10: Commit** `feat(mobile): full-screen photo viewer and shared photo cache`.

### Task 2: Report list and detail

**Files:**
- Create: `mobile/lib/core/sync/saved_list.dart`, `mobile/lib/features/work/field_reports.dart`, `mobile/lib/features/work/report_list_screen.dart`, `mobile/lib/features/work/report_detail_screen.dart`
- Modify: `mobile/lib/core/network/api_client.dart`, `mobile/lib/app.dart`, `mobile/lib/features/field_ops/field_ops_launcher_screen.dart`, both `.arb` files
- Test: `mobile/test/saved_list_test.dart`, `mobile/test/report_list_test.dart`

**Interfaces:**
- Consumes: `PhotoThumb`, `RemotePhoto` (Task 1)
- Produces:

```dart
class SavedList {
  const SavedList(this.items, this.loadedAt, {this.offline = false});
  final List<Map<String, Object?>> items;
  final DateTime? loadedAt; // null: nothing was ever saved
  final bool offline;
}
class SavedListSource {
  SavedListSource({required Future<LocalDatabase> Function() database, Future<bool> Function()? refresh, DateTime Function() now = DateTime.now});
  Future<SavedList> load(String farmId, String kind, Future<List<Map<String, Object?>>> Function() fetch);
  Future<SavedList?> saved(String farmId, String kind);
}
final savedListProvider = Provider<SavedListSource>(...);

// ApiClient
Future<List<Map<String, Object?>>> fieldReports(String farmId, {int limit = 50});
Future<List<Map<String, Object?>>> allReportTemplates(String farmId); // ?all=true

class FieldReport { // fromJson
  final String id, templateId; final String? zoneId, workOrderId, reportedBy;
  final Map<String, Object?> answers; final DateTime observedAt;
  final double? latitude, longitude, accuracyM;
  final List<AttachmentRef> photos; final bool waiting;
}
List<FieldReport> mergeReports(List<FieldReport> sent, List<SyncRecord> records);
String answerText(AppLocalizations l10n, TemplateField field, Object? answer);
```

- Routes: `/reports`, `/reports/:id`. Saved kinds: `field_report`, `report_template_all`.

- [ ] **Step 1: Write the failing `SavedListSource` tests** with an in-memory database:
  - `offline returns the saved items and their time`
  - `403 clears the saved items and rethrows`
  - `an empty farm differs from one never loaded`: after loading `[]`, `loadedAt` is not null.
  - `farm A data is never returned for farm B`
- [ ] **Step 2: Implement `SavedListSource`** on `cacheDocs`/`readDocs`, using the `_saved` stamp row from `SensorsRepository`. Leave `SensorsRepository` unchanged.
- [ ] **Step 3: Write the failing report tests:**
  - `waiting reports come first and are not doubled`: a queued `field_report` record with the same id as a sent report appears once, as sent.
  - `an old report uses the labels of its own form version`: two versions of a form with different labels; the detail shows the older label.
  - `an unknown form still lists its answers`: no template found; the raw keys and values show.
  - `answers`: `null` gives "Not answered", `false` gives "No", `0` gives "0".
  - `the detail follows the language`: Indonesian labels under `Locale('id')`.
  - `switching farm drops a late answer`: change the active farm before `fetch` completes; the list shows nothing from the first farm.
- [ ] **Step 4: Run** `flutter test test/saved_list_test.dart test/report_list_test.dart`. Expected: the report tests fail.
- [ ] **Step 5: Implement the model, screens and routes.** Read the queued body from `SyncRecord.payload['body']`. Show `DataAsOf` for the load time. Add a "Past reports" tile next to the two report tiles in the launcher, under the same `field_ops` condition.

  | Key | EN | ID |
  |---|---|---|
  | `reportsTitle` | Past reports | Laporan sebelumnya |
  | `reportsEmpty` | No reports yet. | Belum ada laporan. |
  | `reportsNothingSaved` | Connect once to load reports. | Sambungkan sekali untuk memuat laporan. |
  | `reportWaiting` | Waiting to send | Menunggu dikirim |
  | `reportByYou` | You | Anda |
  | `reportByOther` | Another member | Anggota lain |
  | `reportUnknownForm` | Unknown form | Formulir tidak dikenal |

- [ ] **Step 6: Run** `flutter test` and `flutter analyze`. Expected: all pass.
- [ ] **Step 7: Update the docs and commit** `feat(mobile): report list and detail`.

---

## Slice 2: map pins (`feat/mobile-map-pins`)

### Task 3: Pin positions and grouping

**Files:**
- Create: `mobile/lib/features/map/work_pins.dart`
- Test: `mobile/test/work_pins_test.dart`

**Interfaces:**
- Produces:

```dart
({double lat, double lon})? pointInside(Map<String, Object?> geometry);

class WorkPin {
  final String zoneId, zoneName; final double lat, lon;
  final List<AlertItem> alerts; final List<WorkOrder> orders;
  int get count; // alerts + orders
  String get tone; // 'critical' | 'warning' | 'work'
}
({List<WorkPin> pins, int withoutPlace}) buildWorkPins({
  required Map<String, Object?> features, required List<AlertItem> alerts,
  required List<WorkOrder> orders, required String? userId, required bool seesAll,
});
Map<String, Object?> workPinGeoJson(List<WorkPin> pins); // properties: zoneId, icon
String pinIcon(WorkPin pin); // 'pin-<tone>-<1..9|9plus>'
```

- [ ] **Step 1: Write the failing tests:**
  - `a square gives its middle`
  - `an L shape gives a point inside it`
  - `a ring gives a point outside the hole`
  - `a multipolygon uses its largest part`
  - `missing geometry gives null`
  - `one pin per zone, coloured by the worst item`: one `WARNING` and one `CRITICAL` alert plus one order give one pin, tone `critical`, count 3.
  - `closed orders and resolved alerts are left out`
  - `a field operator does not see another person's order`, and `seesAll: true` does.
  - `items with no zone or no shape are counted`: `withoutPlace == 2` for one of each.
  - `ten items use the 9plus icon`
- [ ] **Step 2: Run** `flutter test test/work_pins_test.dart`. Expected: compile error.
- [ ] **Step 3: Implement.** `pointInside`: use the area centroid if it is inside the outer ring and outside all holes. Otherwise take a horizontal line through the centroid's latitude, intersect it with every ring, and return the middle of the longest inside segment.
- [ ] **Step 4: Run the tests again.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(mobile): work out map pin positions`.

### Task 4: Pins on the map

**Files:**
- Modify: `mobile/lib/features/map/farm_map_screen.dart`, both `.arb` files
- Create: `mobile/lib/features/map/work_pin_sheet.dart`
- Test: `mobile/test/work_pin_sheet_test.dart`

**Interfaces:**
- Consumes: everything Task 3 produces.
- Produces: `class WorkPinSheet extends StatelessWidget { const WorkPinSheet({super.key, required this.pin}); }`

- [ ] **Step 1: Write the failing sheet tests:** `lists alerts before orders`; `tapping an order opens /work/:id`; `tapping an alert opens AlertDetailScreen`; `no overflow at text scale 1.5` in both languages.
- [ ] **Step 2: Implement `WorkPinSheet`** with `BumiBottomSheet` and `BumiCard`.
- [ ] **Step 3: Draw the pins.** Follow `_drawTrackers`: source `work-pins`, symbol layer `work-pin-icon`, above the farm shapes and below the trackers. Paint each pin image with its count in Dart, as `_emojiPng` does. The online map styles have no glyphs, so map text labels would not show.
- [ ] **Step 4: Keep pins current.** Redraw when alerts or work orders change. Changing the basemap resets the style, so reset the pin-layer flag wherever `_trackerLayersAdded` is reset.
- [ ] **Step 5: Handle taps** in `_onMapClick`, after trackers and before farm shapes. Add a "Tasks & alerts" switch to the layer sheet, on by default, and the `mapPinsWithoutPlace` line to the zone sheet when the count is above 0.

  | Key | EN | ID |
  |---|---|---|
  | `mapPinsLayer` | Tasks & alerts | Tugas & peringatan |
  | `mapPinsWithoutPlace` | {count} item(s) have no place on the map | {count} item tidak punya lokasi di peta |

- [ ] **Step 6: Run** `flutter test` and `flutter analyze`. Expected: all pass.
- [ ] **Step 7: Check on a device or the emulator:** pins appear, survive a basemap change, and open the right item.
- [ ] **Step 8: Update the docs and commit** `feat(mobile): alert and work order pins on the farm map`.

---

## Slice 3: small screens (`feat/mobile-health-compare`)

If slice 1 has not been merged, bring `saved_list.dart` and its test from Task 2 first.

### Task 5: Device health screen

**Files:**
- Create: `mobile/lib/features/sensors/device_health_screen.dart`
- Modify: `mobile/lib/core/network/api_client.dart`, `mobile/lib/app.dart`, `mobile/lib/features/sensors/sensors_screen.dart`, both `.arb` files
- Test: `mobile/test/device_health_test.dart`

**Interfaces:**
- Consumes: `SavedListSource` (Task 2)
- Produces: `Future<List<Map<String, Object?>>> deviceHealth(String farmId)` on `ApiClient`; `int deviceRank(Map<String, Object?> d)` (0 service due, 1 stale, 2 fine); route `/sensors/devices`; saved kind `device_health`.

- [ ] **Step 1: Write the failing tests:**
  - `service due comes first, then silent, then fine`
  - `missing battery shows a dash`: `lastBatteryV: null` and `batteryRunwayDays: null` show `—`, and no `0`.
  - `never seen is not shown as fine`: `lastSeenAt: null` shows `deviceNeverSeen`.
  - `a saved copy older than 3 minutes shows no "OK" badge`, as in `expirePlaces`.
  - `a simulated device is labelled`
  - `switching farm drops a late answer`
- [ ] **Step 2: Run** `flutter test test/device_health_test.dart`. Expected: compile error.
- [ ] **Step 3: Implement.** Open it from an app-bar button on `SensorsScreen`. Require the `sensors` scope and the `water_iot` module.

  | Key | EN | ID |
  |---|---|---|
  | `deviceHealthTitle` | Device health | Kondisi perangkat |
  | `deviceHealthEmpty` | No devices on this farm. | Belum ada perangkat di kebun ini. |
  | `deviceServiceDue` | Battery service due | Baterai perlu diservis |
  | `deviceSilent` | Not reporting | Tidak mengirim data |
  | `deviceReporting` | Reporting | Mengirim data |
  | `deviceNeverSeen` | Never seen | Belum pernah terhubung |
  | `deviceSimulated` | Simulated | Simulasi |
  | `deviceBatteryDays` | About {days} days left | Sisa sekitar {days} hari |

- [ ] **Step 4: Run** `flutter test` and `flutter analyze`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(mobile): device health screen`.

### Task 6: Farm comparison screen

**Files:**
- Create: `mobile/lib/features/farm_context/farm_compare_screen.dart`
- Modify: `mobile/lib/core/network/api_client.dart`, `mobile/lib/app.dart`, `mobile/lib/features/profile/profile_screen.dart`, both `.arb` files
- Test: `mobile/test/farm_compare_test.dart`

**Interfaces:**
- Consumes: `SavedListSource` (Task 2)
- Produces: `Future<List<Map<String, Object?>>> farmsBenchmark()` on `ApiClient` (the `farms` list, with `asOfDate` added to each row); `bool canCompareFarms(SessionState s)`; route `/farms/compare`; saved kind `farm_benchmark`, stored under farm id `all`.

- [ ] **Step 1: Write the failing tests:**
  - `offered only to supervisors and above with two farms`: true for a supervisor with two farms; false for a supervisor with one and an operator with two.
  - `missing figures show a dash`: `waterStressPct: null` shows `—`.
  - `zero is shown as zero`: `activeAlerts: 0` shows `0`.
  - `farms are listed by name, not by result`
  - `no overflow at text scale 1.5` in both languages.
- [ ] **Step 2: Run** `flutter test test/farm_compare_test.dart`. Expected: compile error.
- [ ] **Step 3: Implement** one `BumiCard` per farm; no table and no sideways scrolling. Open it from Profile, below the farm section.

  | Key | EN | ID |
  |---|---|---|
  | `compareFarmsTitle` | Compare farms | Bandingkan kebun |
  | `compareAlertsPer100Ha` | Alerts per 100 ha | Peringatan per 100 ha |
  | `compareWaterStress` | Zones short of water | Zona kekurangan air |
  | `compareSilentSensors` | Sensors not reporting | Sensor tidak mengirim data |
  | `compareCompleteness` | Water data complete | Kelengkapan data air |

- [ ] **Step 4: Run** `flutter test` and `flutter analyze`. Expected: all pass.
- [ ] **Step 5: Update the docs and commit** `feat(mobile): farm comparison screen`.

---

## Slice 4: typefaces (`feat/mobile-fonts`)

### Task 7: Bundle Plus Jakarta Sans and Fraunces

**Files:**
- Create: `mobile/assets/fonts/PlusJakartaSans-Variable.ttf`, `mobile/assets/fonts/Fraunces-Variable.ttf`, their two licence files
- Modify: `mobile/pubspec.yaml`, `mobile/lib/core/theme/app_theme.dart`
- Test: `mobile/test/theme_test.dart`

**Interfaces:**
- Produces: font families `PlusJakartaSans` and `Fraunces`.

- [ ] **Step 1: Ask the owner before downloading** the two variable `.ttf` files and `OFL.txt` files from the `google/fonts` repository. The web packages contain only `.woff2`, which Flutter cannot load.
- [ ] **Step 2: Check the digits.** Load Plus Jakarta Sans with `FontLoader` in a test and measure `1111` and `8888` with `FontFeature.tabularFigures()`. Name the test `digits have equal width`. If it fails, keep `Inter` for every style that uses `tabularFigures` and make the test check that font.
- [ ] **Step 3: Write failing theme tests:** `text uses PlusJakartaSans`; `the sign-in headline uses Fraunces`; `buttons use the text font` (the family is set separately at `app_theme.dart:109`).
- [ ] **Step 4: Implement.** Replace `Georgia` in `editorialHeadline`, keeping the serif fallbacks. Remove the Inter file only if nothing uses it.
- [ ] **Step 5: Run** `flutter test`. Expected: all pass, including the overflow checks in `typography_contrast_test.dart`. Fix any overflow in the layout; do not shrink the text.
- [ ] **Step 6: Compare the built APK size** before and after, and give both figures in the pull request.
- [ ] **Step 7: Update the docs and commit** `feat(mobile): bundle the web typefaces`.

---

## Slice 5: offline map (`feat/offline-map-packs`)

### Task 8: Prove a local map file works (throwaway)

Do this before any other work in this slice. Do not merge the code.

- [ ] **Step 1: Ask the owner before downloading** the `pmtiles` tool and a small test extract. Cut about 5 × 5 km around a demo farm, zoom 0 to 15.
- [ ] **Step 2: Load it in the app on Android** from the app's own folder. Try the source URLs `pmtiles://file:///<absolute path>` and then `pmtiles://file://<absolute path>`, with flight mode on.
- [ ] **Step 3: Check labels.** Copy glyph files to the app's folder and set `glyphs` to `file://<folder>/{fontstack}/{range}.pbf`.
- [ ] **Step 4: Repeat on iOS** if a Mac is available. Otherwise record iOS as not checked in Part 3 of `about_project.md`.
- [ ] **Step 5: Record the result here:** the working URL form, the file size, and whether labels show.
- [ ] **Step 6: Decide.** If local files work, continue. If they do not, stop and revise Tasks 9 and 10 to use the plugin's `downloadOfflineRegion` with tiles served by our own server.

**Result (30 December 2026, Android emulator, flight mode):** local files work. Source URL `pmtiles://file://<absolute path>` (the path starts with `/`), glyphs `file://<folder>/{fontstack}/{range}.pbf`, labels show. A 5 x 5 km extract to zoom 15 was 3.1 MB; the two glyph ranges are 204 KB. iOS was not checked.

- [ ] **Step 7: Confirm the licence.** Ask Protomaps, or find it in their terms, whether per-farm extracts may be copied to phones with attribution. Record the answer in the spec. Do not release this slice without it.

### Task 9: Server cuts and serves the farm's map file

**Files:**
- Create: `backend/src/main/java/com/bumi/agropastura/gis/service/MapPackService.java`, `backend/src/main/java/com/bumi/agropastura/gis/MapPackController.java`, `docs/ops/offline-map-packs.md`
- Modify: `backend/src/main/resources/application.yml`
- Test: `backend/src/test/java/com/bumi/agropastura/gis/MapPackServiceTest.java`, `backend/src/test/java/com/bumi/agropastura/gis/MapPackApiTest.java`

**Interfaces:**
- Consumes: `SpatialQueryDao.farmBbox(UUID)` → `[west, south, east, north]`, or null
- Produces:

```java
public record MapPackDto(boolean available, String reason, String version, Long byteSize, String sha256) {}
// reason: null | "not_configured" | "no_map" | "too_large" | "failed"
public MapPackDto info(UUID farmId);
public Optional<Path> file(UUID farmId, String version);
static double[] padded(List<Double> bbox, double km);
```

- `GET /api/v1/farms/{farmId}/map-pack` returns `MapPackDto`.
- `GET /api/v1/farms/{farmId}/map-pack/{version}/content` returns `application/octet-stream` with its length; 404 for an unknown version.
- Both require farm membership at `FIELD_OPERATOR`, like the existing tile endpoint.
- Settings: `bumi.map-packs.source` (`BUMI_MAP_PACKS_SOURCE`, blank by default), `.dir` (`BUMI_MAP_PACKS_DIR`, `data/map-packs`), `.tool` (`BUMI_MAP_PACKS_TOOL`, `pmtiles`), `.max-bytes` (`BUMI_MAP_PACKS_MAX_BYTES`, `104857600`).

- [ ] **Step 1: Write the failing service tests**, with the command runner passed in as a fake:
  - `blank source gives not_configured and runs nothing`
  - `a farm with no shapes gives no_map`
  - `padding adds 2 km on every side`: at latitude 0 each side grows by about 0.018 degrees.
  - `an unchanged farm is cut once`: two `info` calls, one command.
  - `a changed boundary or source gives a new version and removes the old file`
  - `two requests at once run one command`
  - `a failed command gives "failed" and leaves no partial file`
  - `a file above max-bytes gives too_large and is deleted`
  - `a version with ../ finds nothing`
- [ ] **Step 2: Run** `mvn test -Dtest=MapPackServiceTest`. Expected: compile error.
- [ ] **Step 3: Implement.** `version` is the first 16 characters of the SHA-256 of the padded bounds plus the source's size and modified time. File: `<dir>/<farmId>-<version>.pmtiles`. Run `<tool> extract <source> <file>.part --bbox=W,S,E,N --maxzoom=15` through `ProcessBuilder` with an argument list, never a shell string. Stop it after 60 seconds, then rename. Lock per farm.
- [ ] **Step 4: Write and run `MapPackApiTest`:** `a non-member gets 403 on both endpoints`; `a member of farm A cannot read farm B's file by its version`. Expected: PASS.
- [ ] **Step 5: Write the runbook** in plain English: how to cut an Indonesia file from a Protomaps build once, where to put it, how often to refresh it (every 3 months is our suggestion), and the disk space it used when you did it.
- [ ] **Step 6: Regenerate the OpenAPI file** the way `OpenApiTest` expects, and run that test.
- [ ] **Step 7: Commit** `feat(gis): serve per-farm offline map files`.

### Task 10: Download, use and delete the pack on the phone

**Files:**
- Create: `mobile/lib/features/map/map_pack_store.dart`, `mobile/lib/features/map/map_pack_card.dart`, `mobile/lib/features/map/offline_map_style.dart`, `mobile/assets/map_glyphs/` (Noto Sans Regular, ranges `0-255` and `256-511`, with `OFL.txt`)
- Modify: `mobile/lib/core/network/api_client.dart`, `mobile/lib/core/db/local_database.dart` (`clearCaches`), `mobile/lib/features/map/farm_map_screen.dart`, `mobile/pubspec.yaml`, both `.arb` files
- Test: `mobile/test/map_pack_test.dart`, `mobile/test/local_database_wipe_test.dart`

**Interfaces:**
- Consumes: `MapPackDto` (Task 9); the URL form recorded in Task 8
- Produces:

```dart
class SavedPack { final String farmId, version, path; final int bytes; final DateTime savedAt; }
class MapPackStore {
  Future<SavedPack?> saved(String farmId);
  Future<SavedPack> download(String farmId, MapPackInfo info, {void Function(double)? onProgress, CancelToken? cancel});
  Future<void> delete(String farmId);
}
String offlineMapStyle({required String packPath, required String glyphDir, required AppColors colors, required String lang});
```

- [ ] **Step 1: Ask the owner before downloading** the glyph files from `protomaps/basemaps-assets`.
- [ ] **Step 2: Write the failing store tests:**
  - `a good download replaces the old pack`
  - `a wrong checksum keeps the old pack and removes the partial file`
  - `a cancelled download keeps the old pack`
  - `a full disk keeps the old pack`: the writer throws `FileSystemException`.
  - `farm A's pack is never returned for farm B`, also when the farm changes during a download.
  - `deleting removes the file and its record`
  - `clearCaches removes map_packs`, in the wipe test file.
- [ ] **Step 3: Implement the store.** Folder `map_packs` beside the database file. Stream to `<farmId>.part` and compute the checksum while writing. Keep the record in `cached_docs`, kind `map_pack`.
- [ ] **Step 4: Write the failing style tests:** the JSON parses; the only source is the local pack; no `http` address appears except in the attribution link; the attribution contains `© OpenStreetMap contributors`; place labels try `name:<lang>` and then `name`.
- [ ] **Step 5: Implement the style** with these layers from the pack, bottom to top: `earth`, `landuse`, `water`, `roads` (wider for `highway` and `major_road`), `buildings`, `places` labels. Take every colour from `AppColors`, so dark mode works.
- [ ] **Step 6: Use it on the map.** The offline basemap uses the pack when there is one, and today's plain background otherwise. The map widget is keyed by `_basemap` only (`farm_map_screen.dart:576`); add the pack version to that key, so a new or deleted pack redraws the map. If the connection drops while the map is open, keep the current basemap and offer a "Use offline map" button.
- [ ] **Step 7: Write the failing card tests:** `shows the size before downloading`; `asks again on mobile data`; `does not ask on Wi-Fi`; `not_configured shows mapPackNotSetUp and no button`; `a newer version shows Update`.
- [ ] **Step 8: Implement the card** in the layer sheet, using `connectivity_plus` for the network type.

  | Key | EN | ID |
  |---|---|---|
  | `mapPackTitle` | Offline map | Peta offline |
  | `mapPackDownload` | Download ({size} MB) | Unduh ({size} MB) |
  | `mapPackUpdate` | Update ({size} MB) | Perbarui ({size} MB) |
  | `mapPackDelete` | Delete offline map | Hapus peta offline |
  | `mapPackSaved` | Saved {date} | Disimpan {date} |
  | `mapPackMobileData` | You are on mobile data. Download {size} MB? | Anda memakai data seluler. Unduh {size} MB? |
  | `mapPackFailed` | Download failed. Your earlier map is unchanged. | Unduhan gagal. Peta sebelumnya tidak berubah. |
  | `mapPackNotSetUp` | Offline maps are not set up for this server. | Peta offline belum disiapkan di server ini. |
  | `mapPackNoShapes` | Draw the farm on the web map first. | Gambar kebun di peta web terlebih dahulu. |
  | `mapPackTooLarge` | This farm's map is too large to download. | Peta kebun ini terlalu besar untuk diunduh. |
  | `mapPackUse` | Use offline map | Pakai peta offline |

- [ ] **Step 9: Run** `flutter test` and `flutter analyze`. Expected: all pass.
- [ ] **Step 10: Check on a real phone:** download on Wi-Fi, turn on flight mode, restart the app, open the map, find the GPS position, see pins and labels, sign out, and confirm the file is gone.
- [ ] **Step 11: Update the docs.** Add the settings and endpoints to Part 1 and the feature to Part 2, delete the finished §4.2 item, and commit `feat(mobile): downloadable offline farm map`.

---

## Order and dependencies

| Slice | Needs | Can run beside |
|---|---|---|
| 1 Photos and reports | post-harvest work merged | 4 |
| 2 Map pins | nothing | 1, 3, 4 |
| 3 Small screens | `SavedListSource` from Task 2 | 2, 4 |
| 4 Typefaces | nothing | all |
| 5 Offline map | Task 8 result; slice 2 merged, because both change `farm_map_screen.dart` | 3 |

All slices edit the two `.arb` files. When two run side by side, expect a small merge there and run `flutter gen-l10n` afterwards.

## Needs a person

- Owner: approve the font, glyph and `pmtiles` downloads.
- Owner: get the licence answer in Task 8, Step 7.
- Operator: 1 server folder with room for the Indonesia map file (size not known until Task 9, Step 5).
- Anyone: an Android phone for Tasks 8 and 10, and an iPhone if iOS is in scope.
