-- =====================================================================
-- 133_resistance_rotation_warning.sql
-- Resistance rotation warning (advisory only):
--   - Adds optional mode_of_action_group to crop_protection_products
--     (populates standard starter groups on global rows from 107)
--   - Adds optional mode_of_action_group to inv_items (covers veterinary
--     products and spray stock items)
--   - Adds lookup indexes for chronological treatment evaluation
-- Never mutates crop_protection_product_versions.
-- =====================================================================

alter table crop_protection_products
    add column if not exists mode_of_action_group text
        check (mode_of_action_group is null or (length(btrim(mode_of_action_group)) > 0 and length(btrim(mode_of_action_group)) <= 64));

-- Populate starter MoA groups on the 8 global crop-protection templates (107).
with moa(code, grp) as (
    values
        ('CP_MANCOZEB',         'FRAC M03'),
        ('CP_AZOXYSTROBIN',     'FRAC 11'),
        ('CP_COPPER_HYDROXIDE', 'FRAC M01'),
        ('CP_ABAMECTIN',        'IRAC 6'),
        ('CP_EMAMECTIN',        'IRAC 6'),
        ('CP_IMIDACLOPRID',     'IRAC 4A'),
        ('CP_GLUFOSINATE',      'HRAC 10'),
        ('CP_NEEM_BIO',         'IRAC UN')
)
update crop_protection_products p
   set mode_of_action_group = m.grp
  from moa m
 where p.organization_id is null
   and upper(p.code) = upper(m.code)
   and p.mode_of_action_group is null;

alter table inv_items
    add column if not exists mode_of_action_group text
        check (mode_of_action_group is null or (length(btrim(mode_of_action_group)) > 0 and length(btrim(mode_of_action_group)) <= 64));

create index if not exists ix_crop_treatments_farm_zone_applied
    on crop_treatments (farm_id, zone_id, applied_at desc, id desc);

create index if not exists ix_livestock_events_herd_treatment
    on livestock_events (farm_id, group_id, observed_at desc, id desc)
    where event_type = 'treatment';

call public.apply_api_policies();
