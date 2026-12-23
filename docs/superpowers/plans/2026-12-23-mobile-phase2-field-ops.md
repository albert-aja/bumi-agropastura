# Mobile Phase 2: Field Operations

Roadmap item in `about_project.md`. Full stack. Phases 3-5 get their own plans.

## Data (`010_field_operations.sql`)
- `work_orders` + `work_order_checklist_items`: status `assigned -> in_progress -> completed`, or `cancelled`.
- `field_report_templates`: append-only versions, `organization_id` null = global. Fields are JSON.
- `field_reports`: append-only, optional GPS fix.
- `attachments`: metadata only; bytes on disk under `bumi.attachments.dir`.
- RLS on every table, read-only for `authenticated`. Writes go through the API.

## API (all under `/api/v1/farms/{farmId}`, gated by module `field_ops`)
| Method | Path | Min role |
|---|---|---|
| GET | `/work-orders` | operator |
| POST | `/work-orders` | supervisor |
| POST | `/work-orders/{id}/begin`, `/complete`, `/checklist/{itemId}` | operator (own or unassigned) |
| GET | `/report-templates` | operator |
| POST | `/report-templates` | manager |
| GET, POST | `/field-reports` | operator |
| POST | `/attachments/init` | operator |
| PUT | `/attachments/{id}/chunks?offset=` | uploader |
| POST | `/attachments/{id}/complete` | uploader |

- Illegal state change = `409`. Repeat of the same change = `200`, no edit.
- Device timestamps are kept (offline work), but rejected if more than 5 min in the future.
- Upload: `init` is idempotent on a client UUID and returns `receivedBytes`. `complete` checks size and SHA-256.

## Mobile
- Work orders and templates cached in SQLite. Every write is queued in `sync_records`, FIFO.
- `My Work`: my open work orders, overdue first. `Tasks`: all, by status.
- Work order screen: start, checklist, photo, complete.
- Report screen: form built from the template.
- GPS only when the user taps the button. No background tracking.
- Photos compressed at capture, queued apart from data, resumed by offset.
- All text EN/ID.

## Not in this phase
Web UI for creating work orders and templates. Photo viewing. Server file storage beyond local disk.
