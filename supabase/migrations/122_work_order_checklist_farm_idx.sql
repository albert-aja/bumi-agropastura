-- Wave 5 (D31): Composite index so work_order_checklist_items page lookups avoid full-table scans.
create index if not exists ix_work_order_checklist_items_farm_order
    on work_order_checklist_items (farm_id, work_order_id, position);
