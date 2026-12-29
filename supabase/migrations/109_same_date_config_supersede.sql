-- 109_same_date_config_supersede.sql
-- Allows immutable same-start-date corrections on calc_config_versions by adding
-- revision + supersedes_id and replacing the strict (module, org, effective_from)
-- unique index with a revisioned unique index.
-- Never updates or deletes historical rows; forbid_mutation() remains untouched.

alter table public.calc_config_versions
    add column if not exists revision integer not null default 1 check (revision > 0),
    add column if not exists supersedes_id uuid references public.calc_config_versions(id);

drop index if exists public.ux_calc_config_scope_effective;

create unique index if not exists ux_calc_config_scope_effective_rev
    on public.calc_config_versions (
        module,
        coalesce(organization_id, '00000000-0000-0000-0000-000000000000'::uuid),
        effective_from,
        revision
    );

comment on column public.calc_config_versions.revision is
    '1-based revision within the same (module, organization_id, effective_from); latest revision wins deterministically.';
comment on column public.calc_config_versions.supersedes_id is
    'Optional pointer to the immediately preceding row for the same (module, organization_id, effective_from).';

call public.apply_api_policies();

