-- 149_parasite_control_v2.sql
-- Livestock Parasite Control V2 (advisory only):
--   - Extends append-only lvs_parasite_schedules with optional post-paddock-move
--     and seasonal window trigger rules (no mutations to historical rows).
--   - Adds index on lvs_grazing for fast latest paddock-move evaluation.
--   - Adds read-only specialist SELECT policy on lvs_grazing for active vet + livestock scope.

alter table lvs_parasite_schedules
    add column if not exists paddock_move_enabled boolean not null default false,
    add column if not exists paddock_move_offset_days integer
        check (paddock_move_offset_days is null or paddock_move_offset_days between 0 and 60),
    add column if not exists season_enabled boolean not null default false,
    add column if not exists season_start_month integer
        check (season_start_month is null or season_start_month between 1 and 12),
    add column if not exists season_start_day integer
        check (season_start_day is null or season_start_day between 1 and 31),
    add column if not exists season_end_month integer
        check (season_end_month is null or season_end_month between 1 and 12),
    add column if not exists season_end_day integer
        check (season_end_day is null or season_end_day between 1 and 31),
    add column if not exists season_label text
        check (season_label is null or length(btrim(season_label)) between 1 and 80);

do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'ck_lvs_parasite_schedules_move_offset'
    ) then
        alter table lvs_parasite_schedules
            add constraint ck_lvs_parasite_schedules_move_offset
            check (not paddock_move_enabled or paddock_move_offset_days is not null);
    end if;

    if not exists (
        select 1 from pg_constraint where conname = 'ck_lvs_parasite_schedules_season_window'
    ) then
        alter table lvs_parasite_schedules
            add constraint ck_lvs_parasite_schedules_season_window
            check (
                not season_enabled or (
                    season_start_month is not null
                    and season_start_day is not null
                    and season_end_month is not null
                    and season_end_day is not null
                )
            );
    end if;
end $$;

create index if not exists ix_lvs_grazing_farm_group_entered
    on lvs_grazing (farm_id, group_id, entered_on desc, id desc);

drop policy if exists lvs_grazing_spec_sel on lvs_grazing;
create policy lvs_grazing_spec_sel on lvs_grazing
    for select using (auth_is_farm_specialist(farm_id, 'vet', 'livestock'));

call public.apply_api_policies();
