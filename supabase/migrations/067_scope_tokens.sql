-- Scope tokens for water, sensors, map and field operations.
-- Existing rows keep their lists, so nobody gains a new scope by this change.
alter table farm_memberships drop constraint ck_fm_scopes;
alter table farm_memberships
    add constraint ck_fm_scopes check (
        cardinality(scopes) > 0
        and scopes <@ array['all', 'crop', 'livestock', 'inventory', 'equipment', 'post_production', 'commerce',
                            'water', 'sensors', 'map', 'field_ops']::text[]
    );
