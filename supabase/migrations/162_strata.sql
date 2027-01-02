-- =====================================================================
-- 162_strata.sql
-- Multi-strata cropping on land zones (canopy / middle / ground) and
-- water-layer labelling on polyculture aquaculture cohorts.
-- Main crop keeps stratum = null and subarea_key = ''; lower/secondary
-- layers use subarea_key = 'layer:' || stratum so batches_no_overlap
-- enforces at most one planned/active crop per layer per zone.
-- =====================================================================

alter table batches
    add column stratum text check (stratum in ('canopy', 'middle', 'ground')),
    add constraint batches_stratum_subarea_ck check (
        (stratum is null and subarea_key = '')
        or (stratum is not null and subarea_key = 'layer:' || stratum)
    ),
    add constraint uq_batches_id_farm unique (id, farm_id);

alter table harvest_reports
    add column batch_id uuid,
    add constraint harvest_reports_batch_fk
        foreign key (batch_id, farm_id) references batches(id, farm_id);

create index ix_harvest_reports_batch on harvest_reports (farm_id, batch_id)
    where batch_id is not null;

alter table aqua_cohorts
    add column water_layer text check (water_layer in ('surface', 'midwater', 'bottom')),
    add constraint aqua_cohorts_water_layer_mode_ck check (
        water_layer is null or culture_mode = 'polyculture'
    );
