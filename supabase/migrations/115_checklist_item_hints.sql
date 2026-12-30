-- =====================================================================
-- 115_checklist_item_hints.sql
-- Optional one-line common-mistake hint on a work-order checklist item.
-- =====================================================================
alter table work_order_checklist_items
    add column watch_out text
        check (watch_out is null or length(btrim(watch_out)) between 1 and 200);

call public.apply_api_policies();
