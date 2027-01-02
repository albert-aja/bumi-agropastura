# Bumi Agropastura — Agent Instructions

## Communication Style
1. **Chat replies only:** Always use the `caveman ultra` skill for chat responses. Keep code, commit messages, `about_project.md`, and EN/ID localization strings in normal, clear prose.

## Git & Branch Workflow
2. **Branch & worktree isolation:** Execute every coding task in its own dedicated branch/worktree so it never conflicts with other ongoing agent sessions. Do not touch unrelated dirty files.
3. **Merge & cleanup:** Do not merge to `main` until approved. Once merged to `main`, delete the feature branch and worktree (and any temporary scratch DB container).
4. **Migrations:** Never edit, rename, or reorder already-merged SQL migrations. Always take the next free migration number at merge time.

## Documentation Rules (`about_project.md`)
5. **Timeless snapshot rule:** `about_project.md` describes only the current state of `main` plus strictly unfinished work (update on feature completion, not on read-only audits). Never write git commit hashes, branch names, worktree paths, PR numbers, test pass/fail counts, old-failure tables, *"pending Docker"*, *"awaiting merge"*, *"First recorded as"*, or *"already in main, can be cleaned up"* lists into `about_project.md`.
6. **Single home for each fact:**
   - **Part 1 (`#s-1`):** architecture, non-negotiable invariants, module/scope matrix, biological catalog, verified LaTeX Formula Reference (`#s-1-6`), Flyway-style migration table (`supabase/migrations/`, `#s-1-7`), and dev-only seed summary.
   - **Part 2 (`#s-2`):** all implemented features on `main` using unique sequential `§2.x` headings and matching `<a id="s-2-N"></a>` anchors, each with a concise plain-English summary outside the fold and a single `<details><summary>Technical detail</summary>...</details>` block underneath. Delete superseded sections instead of keeping `replaced` archives.
   - **Part 3 (`#s-3`):** only genuinely open risks, unconfirmed `PLACEHOLDER` parameters, missing UIs, code defects verified to still exist on `main`, and unverified live-hardware/external-service items.
   - **Part 4 (`#s-4`):** **strictly unfinished work** (`§4.1`–`§4.2`) and unscheduled `💡` ideas (`§4.3`). When a feature ships, move its complete description into Part 2 (and update Part 1 counts/formulas/migrations and Part 3 gaps) and **delete** the finished item from Part 4 — never leave `"(All Phase X tasks complete)"` tombstones or completed roadmap summaries in Part 4. Feel free to add new feature or UI/UX recommendations under `§4.3` marked with `💡`, but never implement unrequested features without approval.
7. **LaTeX rule:** Always escape underscores inside `\text{...}` (e.g., `\text{SENSOR\_DRIFT}`, `\text{sensor\_drift\_mm}`) so Markdown/KaTeX renders without `'_' allowed only in math mode` errors, and keep `{` / `}` braces balanced. Keep code identifiers in inline backticks when outside math mode.
8. **Structural integrity & prose:** Keep edits surgical to minimize merge conflicts. Before committing any `about_project.md` edit, verify unique `§2.x` headings and `<a id="s-..."></a>` anchors, ensure all `(#s-...)` internal links resolve, and verify `<details>` / `</details>` tags are balanced and un-nested. Write `about_project.md` in plain, clear, direct English (no caveman-speak or compressed shorthand).

## Localization & UI Architecture
9. **Bilingual EN/ID everywhere (Web & Mobile):** Never hardcode user-facing text in `.ts`, `.tsx`, or `.dart` files. Put all UI strings in `frontend/src/i18n/en.ts` & `id.ts` and `mobile/lib/l10n/app_en.arb` & `app_id.arb` with 100% EN/ID key parity.
10. **Reusable UI components & design tokens:** Place reusable UI components in their own files (`frontend/src/components/ui/` for Web, `mobile/lib/widgets/ui/` for Mobile) and reuse existing primitives first. Use only `theme/colors.ts` (Web) and `app_colors.dart` (Mobile) — zero raw hex codes.

## Non-Negotiable Platform Guardrails
11. **Advisory-only & non-diagnostic:** Zero pump/valve/actuator control endpoints, no veterinary/agronomic diagnoses, and no banking/payment disbursement.
12. **Append-only & immutable versions:** Never mutate or delete historical ledgers, calculation runs/results, or `*_profile_versions` rows. Corrections are new records/versions.
13. **Zero-vs-missing integrity:** Blank or unrecorded inputs stay `NULL` / `missing` (rendered as `—`), never silently coerced to `0`, `NaN`, or `Infinity`.
14. **Defense-in-depth & real verification:** Enforce farm/org tenancy, role, module, and scope checks in Java + PostgreSQL RLS. Always run and report real test/build outputs (`mvn test`, `ContractTest`, `tsc --noEmit`, `npm test`, `npm run build`, `flutter analyze`, `flutter test`) — never weaken assertions or claim unrun tests passed.
15. **Dev test data:** Always add new seed data for dev in `099_full_demo_dev_seed.sql` every time a new table is introduced.
16. **Menu Registry & UAT:** Whenever a PR adds, removes, or renames a menuRegistry.ts view, role gate, or core screen label, update docs/uat-ba-scenarios.md (view count + matching BA-* scenario) in the same PR. You are allowed to add new test scenarios too.