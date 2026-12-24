# Mobile UI Revamp Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the Flutter field app the same modern, clean visual system as the web app, on every screen.

**Architecture:** One colour file and one theme carry the look; a small set of global widgets carries the shapes;
screens are rebuilt on those two. Controllers, providers, sync, database and routes do not change.

**Tech Stack:** Flutter 3.44, Material 3, Riverpod, go_router, maplibre_gl, `flutter_test`.

**Spec:** `docs/superpowers/specs/2026-12-24-mobile-ui-revamp-design.md`.
Mockups (local): `<main checkout>/.superpowers/mockups/mobile-revamp.html`.

## Global Constraints

- Work in `C:\D\Project\bumi-mobile-revamp` on a branch `feat/mobile-ui-revamp` cut from `docs/mobile-revamp`
  (it already contains `origin/main`). Paths below are relative to `mobile/`.
- Baseline: `flutter analyze` clean, 44 tests pass. Both stay so after every task.
- Every `Color(0x…)`, `Colors.*` and `'#RRGGBB'` lives in `lib/core/theme/app_colors.dart`.
- User-visible text only in `lib/l10n/app_en.arb` and `app_id.arb`; regenerate with `flutter gen-l10n`, never hand-edit.
- Card radius 20, input radius 16, pill buttons at least 52 dp high.
- No new data, no new function, no control that does nothing. Keep every role, module and scope gate.
- Where mockup and app disagree about content, the app wins, except Home and Field Ops.
- Tests change only where layout changed; never weaken a behaviour assertion.
- After each task: update `about_project.md` (explanation on top, todo at the bottom) in the same commit.

## Review Focus

- Indonesian text with system font at 1.6× on a 360 dp wide screen: no overflow on Home, bottom bar, Field Ops tiles (Tasks 3, 4, 6, 8).
- A very long farm name: top bar keeps sync pill, scan and menu visible, name ellipsizes (Task 4).
- Keyboard open on login and on entry forms: focused field and main button stay reachable by scrolling (Tasks 5, 8).
- Large counts (999 queued, 999 alerts): pill, badge and stat card do not overflow (Tasks 4, 6).
- Field operator: alerts show no acknowledge or resolve, plan-irrigation tile is absent (existing tests, kept; Tasks 8, 9).

## Shared test helper (created in Task 1)

`test/support/ui_harness.dart`:

```dart
Widget wrapUi(Widget child, {Locale locale = const Locale('en'), double textScale = 1.0});
// MaterialApp(theme: buildAppTheme(), localizations, MediaQuery textScaler) around Scaffold(body: child)
void phoneScreen(WidgetTester tester); // 360x800 logical, devicePixelRatio 1, reset on tearDown
```

A "no overflow" test is: `phoneScreen`, pump with `locale: id, textScale: 1.6`, `expect(tester.takeException(), isNull)`.

---

### Task 1: Colours, theme, font

**Files:**
- Create: `lib/core/theme/app_colors.dart`, `lib/core/theme/app_theme.dart`, `test/support/ui_harness.dart`, `test/theme_test.dart`, `assets/fonts/Inter-Variable.ttf`, `assets/fonts/OFL.txt`
- Modify: `lib/app.dart`, `pubspec.yaml`

**Interfaces (produces):**
- `abstract final class AppColors` with `static const Color` `page #F6F7F4, card #FFFFFF, border #E6E9E2, text #17231A, muted #69766B, brand #1F6B3A, side #122A1C, water #2477B3, ok #2E8B4F, warning #C77D0A, critical #C0392B, okTint #E8F4EC, warningTint #FDF1DD, criticalTint #FBE9E7, infoTint #E6F0F7, track #ECEEE9, sun #F3D58B`
- `static String hex(Color c)` returning `#RRGGBB` upper case (for map styles)
- `ThemeData buildAppTheme()`
- `AppRadius.card = 20`, `AppRadius.input = 16`, `AppSpace.screen = 18`, `AppSpace.gap = 12` (in `app_theme.dart`)

- [ ] **Step 1:** Ask the product owner before downloading Inter (file, source `github.com/rsms/inter` release, size, OFL licence). If refused, leave the system font and drop the font lines below.
- [ ] **Step 2:** Write `test/theme_test.dart`:

```dart
test('colour literals live only in app_colors.dart', () {
  // Directory('lib') *.dart except lib/l10n and app_colors.dart
  final re = RegExp(r"Color\(0x|Color\.from|\bColors\.|'#[0-9A-Fa-f]{6}");
  expect(offenders.difference(pending), isEmpty);
  expect(pending.difference(offenders), isEmpty, reason: 'remove cleaned files from pending');
});
test('theme uses the palette', () {
  final t = buildAppTheme();
  expect(t.scaffoldBackgroundColor, AppColors.page);
  expect(t.colorScheme.primary, AppColors.brand);
  expect(AppColors.hex(AppColors.brand), '#1F6B3A');
  expect(t.filledButtonTheme.style!.minimumSize!.resolve({})!.height, greaterThanOrEqualTo(52));
});
```

`pending` starts as the files that have literals today: `core/widgets/outdoor_button.dart`, `core/widgets/sync_status_pill.dart`, `features/alerts/alerts_screen.dart`, `features/auth/login_screen.dart`, `features/auth/offline_pin_screen.dart`, `features/field_ops/field_ops_launcher_screen.dart`, `features/home/home_screen.dart`, `features/map/farm_map_screen.dart`, `features/ops/ops_screen.dart`, `features/shell/mobile_shell.dart`, `features/stock/stock_screen.dart`, `features/work/report_screen.dart`, `features/work/work_list.dart`. Each later task removes its files; the set is empty after Task 11.

- [ ] **Step 3:** `flutter test test/theme_test.dart` → FAIL (files missing).
- [ ] **Step 4:** Implement both theme files. `ColorScheme.light` set explicitly (no `fromSeed`); themes for app bar (page background, flat, dark text), card (white, radius 20, no border, soft shadow from `AppColors.text` at 5 %), filled / outlined / text buttons (`StadiumBorder`), input decoration (filled white, radius 16, border colour `border`), chips, dialog, bottom sheet (top radius 28, drag handle), snack bar, navigation bar. `fontFamily: 'Inter'`, tabular figures on number styles. `lib/app.dart` uses `theme: buildAppTheme()`.
- [ ] **Step 5:** `flutter test && flutter analyze` → pass. Commit `feat(mobile): colour file and app theme`.

### Task 2: Global widgets

**Files:**
- Create in `lib/core/widgets/`: `app_card.dart`, `status_chip.dart`, `headings.dart`, `list_row_card.dart`, `action_tile.dart`, `kpi_card.dart`, `buttons.dart`, `states.dart`, `dialogs.dart`; `test/widgets_test.dart`

**Interfaces (produces):**

```dart
enum Tone { neutral, ok, warning, critical, info }
AppCard({required Widget child, Tone tone = Tone.neutral, VoidCallback? onTap, EdgeInsets? padding});
StatusChip({required String label, required Tone tone, IconData? icon});
PageTitle(String title, {String? subtitle});
SectionHeader(String title, {String? actionLabel, VoidCallback? onAction});
ListRowCard({IconData? icon, required String title, String? subtitle, Widget? trailing, VoidCallback? onTap});
ActionTile({required IconData icon, required String label, required VoidCallback onTap});
typedef Kpi = ({String label, int value, Tone tone});
KpiCard({required List<Kpi> items}); // 4 across; 2x2 when textScaler.scale(1) > 1.2
PrimaryButton({required String label, VoidCallback? onPressed, IconData? icon}); // builds a FilledButton, full width
SecondaryButton({required String label, VoidCallback? onPressed, IconData? icon, bool danger = false}); // OutlinedButton
BottomActionBar({required Widget child}); // SafeArea, screen padding
EmptyState({required IconData icon, required String message});
ErrorBanner({required String message, Tone tone = Tone.critical, IconData icon});
LoadingState();
Future<T?> showAppSheet<T>(BuildContext context, {required WidgetBuilder builder});
AppDialog({required String title, required Widget content, required List<Widget> actions});
```

- [ ] **Step 1:** Write tests: `'StatusChip shows its word, not colour alone'`; `'KpiCard is one row at scale 1 and two rows at 1.6'` (compare `tester.getTopLeft` of first and third label: same dy at 1.0, different at 1.6); `'KpiCard with 999 values has no overflow on 360 wide'`; `'PrimaryButton is a FilledButton at least 52 high'`; `'SectionHeader hides the action when onAction is null'`.
- [ ] **Step 2:** `flutter test test/widgets_test.dart` → FAIL.
- [ ] **Step 3:** Implement. Widgets take colours only from `AppColors`, shapes only from the theme. Tone maps to (foreground, tint): neutral (muted, track), ok, warning, critical, info (water, infoTint).
- [ ] **Step 4:** Tests pass. Commit `feat(mobile): shared UI widgets`.

### Task 3: Sync pill and bottom bar

**Files:**
- Modify: `lib/core/widgets/sync_status_pill.dart`; Create: `lib/core/widgets/floating_nav_bar.dart`; `test/frame_widgets_test.dart`

**Interfaces (produces):** `FloatingNavBar({required int index, required ValueChanged<int> onSelected, required List<NavItem> items})`, `typedef NavItem = ({IconData icon, IconData selectedIcon, String label, int badge});`. `SyncStatusPill` keeps its constructor.

- [ ] **Step 1:** Tests: `'only the selected tab shows its label'`; `'unselected tab is still reachable by semantics label'` (`find.bySemanticsLabel('Tasks')`); `'badge shows the alert count'`; `'bar has no overflow in Indonesian at 1.6'`; `'pill shows 999 queued without overflow'`. Each tab's tap target is at least 48×48.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement: `side` pill with margin, selected item white with icon and label (label `Flexible`, ellipsis), others icon only with `Tooltip` and `Semantics`. Pill: tinted `StatusChip` style, same five states and priority order as now.
- [ ] **Step 4:** Pass; remove `sync_status_pill.dart` from `pending`. Commit `feat(mobile): floating bottom bar and sync pill`.

### Task 4: Shell

**Files:**
- Modify: `lib/features/shell/mobile_shell.dart`, `lib/l10n/app_en.arb`, `app_id.arb`; Create: `test/shell_test.dart`

**Interfaces (consumes):** `FloatingNavBar`, `SyncStatusPill`, `AppDialog`, `showAppSheet`. New key `menuTooltip` = "Menu" / "Menu".

- [ ] **Step 1:** Tests (override `sessionControllerProvider` and `fieldWorkProvider` as `test/work_screens_widget_test.dart` does; host in a `GoRouter` with a `/scan` stub): `'menu holds language and sign out'` (tap `find.byTooltip('Menu')`, expect the two labels); `'scan button opens /scan'`; `'long farm name ellipsizes and actions stay on screen'` (360 wide, scale 1.6, `takeException` null).
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement: app bar `side` background with white foreground; farm `DropdownButton` with `isExpanded: true` and ellipsis; actions = sync pill, scan (`context.push('/scan')`, tooltip `actionScan`), `PopupMenuButton` with `languageToggleLabel` (`toggleLocale`) and `logoutMenu` (`_handleSignOut`). Keep the unsynced-records sign-out dialogs, on `AppDialog`. `SyncSheet` opens through `showAppSheet`. `FloatingNavBar` replaces `NavigationBar`, same four routes and badge count.
- [ ] **Step 4:** Pass; drop file from `pending`. Commit `feat(mobile): new app frame`.

### Task 5: Login and PIN

**Files:**
- Create: `lib/core/widgets/farm_scene.dart`; Modify: `lib/features/auth/login_screen.dart`, `offline_pin_screen.dart`, ARB files; `test/auth_screens_test.dart`

**Interfaces (produces):** `FarmScene()` — `CustomPainter` hills, sun and furrows from the mockup, colours `brand`, `ok`, `side`, `sun`. New key `loginHeadline` = "Know your water before you irrigate." / copy the Indonesian string of the web login headline from `frontend/src/i18n/id.ts`; if the web has not landed it, use "Kenali air lahan sebelum mengairi.".

- [ ] **Step 1:** Tests: `'login shows logo, headline, fields, PIN link and language switch'`; `'sign in button is reachable with the keyboard open'` (set `tester.view.viewInsets` bottom 320 on 360×800, `ensureVisible(find.text('Sign In'))`, no exception); `'PIN screen keeps its error text for a short PIN'`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Login: scene full height, `assets/logo.png` on a white rounded badge (its wordmark is dark), headline white, form in a page-coloured panel with top radius 30, all in one scroll view. Errors use `ErrorBanner`; button is `PrimaryButton`; `loginMissingConfig` state stays. PIN: centred, same components.
- [ ] **Step 4:** Pass; drop both files from `pending`. Commit `feat(mobile): login and PIN screens`.

### Task 6: Home

**Files:**
- Modify: `lib/features/home/home_screen.dart`, ARB files; Create: `test/home_screen_test.dart`

**Interfaces (consumes):** `KpiCard`, `SectionHeader`, `WorkOrderTile`, `AppCard`, `StatusChip`, `ErrorBanner`. New key `seeAll` = "See all" / "Lihat semua". `homeQuickActions` is deleted from both ARB files.

- [ ] **Step 1:** Tests: `'shows the four counts'`; `'no farm access shows farmNoAccess and nothing else'`; `'auth pause banner appears when refresh is required'`; `'see all on work goes to /tasks and on alerts to /alerts'`; `'no Field Ops shortcut button'`; `'no overflow in Indonesian at 1.6 with 999 queued'`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement: `side` header block with rounded bottom holding `homeGreeting` and the role line, `KpiCard` overlapping it by about 40 dp (queued neutral, conflicts critical when > 0, open alerts warning when > 0, zones neutral), then my work and active alerts with the existing filters, limits and empty texts. `/tasks` and `/alerts` via `context.go`.
- [ ] **Step 4:** Pass; drop file from `pending`; delete `_MetricCard`. Commit `feat(mobile): new home`.

### Task 7: Tasks, work order, report

**Files:**
- Modify: `lib/features/tasks/tasks_screen.dart`, `work/work_list.dart`, `work/work_order_screen.dart`, `work/report_screen.dart`; `test/work_screens_widget_test.dart`

- [ ] **Step 1:** Add tests: `'work tile shows status and overdue as words'` (`find.byType(StatusChip)` with `workStatus*`; `workOverdue` text present); `'complete button sits in the bottom bar'` (`find.descendant(of: find.byType(BottomActionBar), matching: find.text('Complete work'))`); same for `'Save report'`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Restyle: tiles as `AppCard` with `StatusChip` (in progress warning, completed ok, assigned and cancelled neutral, overdue and high priority critical); checklist in one `AppCard`; photo, location and report-issue as `SecondaryButton`; start / complete / save in `BottomActionBar` through `Scaffold.bottomNavigationBar`; `EmptyState` for no tasks, not found and no templates.
- [ ] **Step 4:** All work tests pass; drop `work_list.dart` and `report_screen.dart` from `pending`. Commit `feat(mobile): tasks, work order and report screens`.

### Task 8: Field Ops and entry forms

**Files:**
- Modify: `lib/features/field_ops/field_ops_launcher_screen.dart`, `ops/ops_screen.dart`, `core/widgets/tri_state_number_field.dart`; Create: `test/field_ops_test.dart`; Delete at end of Task 10: `outdoor_button.dart`

- [ ] **Step 1:** Tests: `'field operator has no Plan Irrigation tile, supervisor has'`; `'livestock section hidden without the module'`; `'equipment tile needs field_ops module and equipment scope'`; `'tiles do not overflow in Indonesian at 1.6'`; `'ops Save is in the bottom bar and reachable with keyboard open'`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Field Ops: `PageTitle`, `SectionHeader`s, two columns of `ActionTile` (rows sized by content, not a fixed aspect ratio; one column when text scale > 1.4), same conditions and `notifyComingSoon` fallbacks as now. Ops form: hold card and invalid text on `ErrorBanner`, replace note as `AppCard(tone: info)`, Save in `BottomActionBar`. Tri-state field: `AppCard`, same chips and callbacks.
- [ ] **Step 4:** Pass including `ops_test.dart` and `tri_state_number_field_test.dart`; drop both files from `pending`. Commit `feat(mobile): field ops grid and entry forms`.

### Task 9: Alerts, sync sheet, conflict compare

**Files:**
- Modify: `lib/features/alerts/alerts_screen.dart`, `work/sync_sheet.dart`, `work/conflict_compare.dart`; `test/alerts_role_widget_test.dart`

- [ ] **Step 1:** Add tests: `'severity is a chip with a word'` (`CRITICAL` inside `StatusChip`); `'ack and resolve dialogs are AppDialog'`. Existing role and reason-required tests stay unchanged.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Alerts: `AppCard` per alert, severity chip (critical / warning / info), status as muted text, view-only note as `AppCard(tone: info)`, buttons `SecondaryButton` and `PrimaryButton` side by side, `EmptyState`. Sync sheet: `ListRowCard` rows, discard as `SecondaryButton(danger: true)`, `PrimaryButton` sync now, compare view on `AppDialog`.
- [ ] **Step 4:** Pass; drop `alerts_screen.dart` from `pending`. Commit `feat(mobile): alerts and sync sheet`.

### Task 10: Stock and equipment

**Files:**
- Modify: `lib/features/stock/stock_screen.dart`, `ops/equipment_screen.dart`; `test/stock_test.dart`; Delete: `lib/core/widgets/outdoor_button.dart`

- [ ] **Step 1:** Add tests: `'expired stock shows a critical chip with words'`; `'equipment status is a chip'`; `'stock Save is in the bottom bar'`. Keep the `Key('stockTargetType')`, `Key('stockTarget')`, `Key('stockQuantity')` keys.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Rows as `ListRowCard` (available/on-hand subtitle; queued chip warning, expired chip critical), search field from theme, `EmptyState`, over-available notice `ErrorBanner(tone: warning)`, equipment sheet through `showAppSheet` (operational ok, under repair warning, retired neutral). Delete `OutdoorButton`.
- [ ] **Step 4:** Pass; drop `stock_screen.dart` and `outdoor_button.dart` from `pending`. `grep -r OutdoorButton lib` → nothing. Commit `feat(mobile): stock and equipment screens`.

### Task 11: Map and scan

**Files:**
- Modify: `lib/features/map/farm_map_screen.dart`, `scan/scan_screen.dart`; `test/theme_test.dart`

- [ ] **Step 1:** Empty the `pending` set in `theme_test.dart`; run → FAIL on `farm_map_screen.dart`.
- [ ] **Step 2:** Map style from `AppColors.hex`: background `page`, farm `muted`, block `warning`, zone `ok`, other `water`, my location `critical` with `card` stroke. Full-bleed map, round back button and title pill floating, my-location as round `FloatingActionButton` (tooltip `mapMyLocation`), area details through `showAppSheet`, `EmptyState` when no map.
- [ ] **Step 3:** Scan: round back button app bar, rounded viewfinder frame over the camera, result sheet through `showAppSheet`, `EmptyState` for no camera.
- [ ] **Step 4:** `flutter test && flutter analyze` → pass, `pending` empty. Commit `feat(mobile): map and scan screens`.

### Task 12: Whole-app check

**Files:** Modify: `about_project.md`

- [ ] **Step 1:** `flutter test && flutter analyze` → pass; `flutter build apk --debug` → succeeds.
- [ ] **Step 2:** On a 360 dp phone or emulator, open every screen in EN and ID, as field operator and supervisor, at default and largest text. Tick each: login, PIN, home, tasks, work order, report, field ops, entry form, alerts and both dialogs, sync sheet and compare, sign-out dialog, stock, consumption, equipment and sheet, map and sheet, scan and sheet, empty and error states. No device or camera → say which were not checked.
- [ ] **Step 3:** Ask the product owner to check warning-text contrast outdoors.
- [ ] **Step 4:** Final `about_project.md` section for the redesign. Commit `docs: mobile UI revamp in about_project`.
