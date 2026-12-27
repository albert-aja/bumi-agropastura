# Bumi Agropastura — Agent Instructions

## Communication Style
1. **Chat replies only:** Always use the `caveman ultra` skill for chat responses. Keep code, commit messages, `about_project.md`, and EN/ID localization strings in normal, clear prose.

## Git & Branch Workflow
2. **Branch & worktree isolation:** Execute every coding task in its own dedicated branch/worktree so it never conflicts with other ongoing agent sessions. Do not touch unrelated dirty files.
3. **Merge & cleanup:** Do not merge to `main` until approved. Once merged to `main`, delete the feature branch and worktree (and any temporary scratch DB container).
4. **Migrations:** Never edit, rename, or reorder already-merged SQL migrations. Always take the next free migration number at merge time.

## Project Documentation (`about_project.md`)
5. **Update on feature completion (not read-only audits):** After completing a feature, keep `about_project.md`'s structure (**explanations on top in `§2`, todo list at the bottom in `§4`**):
   - Add a detailed technical explanation under `§2` (matching existing section formatting).
   - Remove the finished item from the `§4` todo list.
   - Keep edits surgical to minimize merge conflicts with parallel branches.
6. **Recommendations allowed, no scope creep:** Feel free to suggest new features, menus, or UI/UX improvements (big or small) under `§4.11` marked with `💡` — never implement unrequested features without approval.

## Localization & UI Architecture
7. **Bilingual EN/ID everywhere (Web & Mobile):** Never hardcode user-facing text in `.ts`, `.tsx`, or `.dart` files. Put all UI strings in `frontend/src/i18n/en.ts` & `id.ts` and `mobile/lib/l10n/app_en.arb` & `app_id.arb` with 100% EN/ID key parity.
8. **Reusable UI components & design tokens:** Place reusable UI components in their own files (`frontend/src/components/ui/` for Web, `mobile/lib/widgets/ui/` for Mobile) and reuse existing primitives first. Use only `theme/colors.ts` (Web) and `app_colors.dart` (Mobile) — zero raw hex codes.

## Non-Negotiable Platform Guardrails
9. **Advisory-only & non-diagnostic:** Zero pump/valve/actuator control endpoints, no veterinary/agronomic diagnoses, and no banking/payment disbursement.
10. **Append-only & immutable versions:** Never mutate or delete historical ledgers, calculation runs/results, or `*_profile_versions` rows. Corrections are new records/versions.
11. **Zero-vs-missing integrity:** Blank or unrecorded inputs stay `NULL` / `missing` (rendered as `—`), never silently coerced to `0`, `NaN`, or `Infinity`.
12. **Defense-in-depth & real verification:** Enforce farm/org tenancy, role, module, and scope checks in Java + PostgreSQL RLS. Always run and report real test/build outputs (`mvn test`, `ContractTest`, `tsc --noEmit`, `npm test`, `npm run build`, `flutter analyze`, `flutter test`) — never weaken assertions or claim unrun tests passed.