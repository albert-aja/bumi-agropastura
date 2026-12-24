# Alert history popup (web): short design

- **Why:** a supervisor can see who acknowledged or resolved an alert, and when.
- **Scope:** web only. History button on each row of the zone Alerts table opens a popup, oldest first: old -> new status, time, actor, reason. EN and ID.
- **Non-goals:** real user names, backend or mobile changes, ActionQueue button.
- **Approaches:** (a) popup over the table, reuses `.map-modal` styles (picked); (b) expanding row, less code but cramped; (c) add names in the backend, clashes with mobile work.
- **Actor:** `You`, `System` (no user id), or `User <first 8 chars of id>`.
