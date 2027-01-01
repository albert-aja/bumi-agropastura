-- Module switches and team changes were updated in place, so nothing kept who changed what.
-- One append-only table, filled by triggers so that every writer is covered in the same transaction.
-- Changes made before this migration cannot be recovered and are not invented.
create table if not exists access_change_logs (
    id              uuid primary key default gen_random_uuid(),
    -- No foreign keys: the history outlives a removed organization or farm.
    organization_id uuid not null,
    -- Null for a change that belongs to the whole organization.
    farm_id         uuid,
    entry_type      text not null check (entry_type in ('module_change', 'team_change')),
    subject_id      uuid not null,
    subject         text not null,
    action          text not null,
    old_value       text,
    new_value       text,
    -- Null means the system did it.
    actor_user_id   uuid,
    created_at      timestamptz not null default now()
);
create index if not exists ix_access_change_logs_org_time on access_change_logs (organization_id, created_at desc);

drop trigger if exists trg_access_change_logs_append_only on access_change_logs;
create trigger trg_access_change_logs_append_only
    before update or delete on access_change_logs
    for each row execute function forbid_mutation();

alter table access_change_logs enable row level security;
drop policy if exists access_change_logs_sel on access_change_logs;
create policy access_change_logs_sel on access_change_logs for select
    using (case when farm_id is null then auth_has_org_role(organization_id, 'field_operator')
                else auth_has_farm_role(farm_id, 'supervisor') end);
-- Only the triggers write. This also stops apply_api_policies() from adding a permissive insert policy.
drop policy if exists access_change_logs_api_ins on access_change_logs;
create policy access_change_logs_api_ins on access_change_logs for insert to bumi_api with check (false);
grant select on access_change_logs to authenticated;
revoke insert, update, delete on access_change_logs from authenticated;

create or replace function public.log_module_change() returns trigger
language plpgsql security definer set search_path = public as $$
begin
    if old.enabled is distinct from new.enabled then
        insert into access_change_logs (organization_id, entry_type, subject_id, subject, action,
                                        old_value, new_value, actor_user_id)
        values (new.organization_id, 'module_change', new.organization_id, new.module_key,
                case when new.enabled then 'enabled' else 'disabled' end,
                case when old.enabled then 'enabled' else 'disabled' end,
                case when new.enabled then 'enabled' else 'disabled' end,
                coalesce(auth.uid(), new.updated_by));
    end if;
    return null;
end $$;

-- The email where the person has a profile, so the log is readable.
create or replace function public.access_subject(p_user_id uuid) returns text
language sql stable security definer set search_path = public as $$
    select coalesce((select email from user_profiles where user_id = p_user_id), p_user_id::text)
$$;

create or replace function public.log_org_member_change() returns trigger
language plpgsql security definer set search_path = public as $$
declare
    v_action text;
begin
    if tg_op = 'INSERT' then
        v_action := 'member_added';
    elsif old.revoked_at is null and new.revoked_at is not null then
        v_action := 'member_deactivated';
    elsif old.revoked_at is not null and new.revoked_at is null then
        v_action := 'member_reactivated';
    elsif old.role is distinct from new.role then
        v_action := 'role_changed';
    else
        return null;
    end if;
    insert into access_change_logs (organization_id, entry_type, subject_id, subject, action,
                                    old_value, new_value, actor_user_id)
    values (new.organization_id, 'team_change', new.user_id, access_subject(new.user_id), v_action,
            case when tg_op = 'UPDATE' then old.role end, new.role,
            coalesce(auth.uid(), new.revoked_by));
    return null;
end $$;

create or replace function public.log_farm_access_change() returns trigger
language plpgsql security definer set search_path = public as $$
declare
    v_action text;
    v_old    text;
    v_new    text;
begin
    v_new := new.role || ' (' || array_to_string(new.scopes, ', ') || ')' || coalesce(' until ' || new.expires_at, '');
    if tg_op = 'INSERT' then
        v_action := case when new.revoked_at is null then 'access_granted' else 'access_revoked' end;
    else
        v_old := old.role || ' (' || array_to_string(old.scopes, ', ') || ')' || coalesce(' until ' || old.expires_at, '');
        if old.revoked_at is null and new.revoked_at is not null then
            v_action := 'access_revoked';
        elsif old.revoked_at is not null and new.revoked_at is null then
            v_action := 'access_granted';
        elsif v_old is distinct from v_new then
            v_action := 'access_changed';
        else
            return null;
        end if;
    end if;
    insert into access_change_logs (organization_id, farm_id, entry_type, subject_id, subject, action,
                                    old_value, new_value, actor_user_id)
    select f.organization_id, f.id, 'team_change', new.user_id, access_subject(new.user_id), v_action,
           v_old, v_new, coalesce(auth.uid(), new.revoked_by)
      from farms f where f.id = new.farm_id;
    return null;
end $$;

create or replace function public.log_invite_change() returns trigger
language plpgsql security definer set search_path = public as $$
declare
    v_action text;
    v_actor  uuid;
begin
    if tg_op = 'INSERT' then
        v_action := 'invite_sent';
        v_actor := new.invited_by;
    elsif old.status is distinct from new.status and new.status = 'revoked' then
        v_action := 'invite_revoked';
        v_actor := new.revoked_by;
    elsif old.status is distinct from new.status and new.status = 'accepted' then
        v_action := 'invite_accepted';
        v_actor := new.accepted_by;
    else
        return null;
    end if;
    insert into access_change_logs (organization_id, farm_id, entry_type, subject_id, subject, action,
                                    new_value, actor_user_id)
    values (new.organization_id, new.farm_id, 'team_change', new.id, new.email, v_action,
            new.org_role, coalesce(v_actor, auth.uid()));
    return null;
end $$;

drop trigger if exists trg_org_module_configs_log on org_module_configs;
create trigger trg_org_module_configs_log after update on org_module_configs
    for each row execute function log_module_change();
drop trigger if exists trg_organization_memberships_log on organization_memberships;
create trigger trg_organization_memberships_log after insert or update on organization_memberships
    for each row execute function log_org_member_change();
drop trigger if exists trg_farm_memberships_log on farm_memberships;
create trigger trg_farm_memberships_log after insert or update on farm_memberships
    for each row execute function log_farm_access_change();
drop trigger if exists trg_org_member_invites_log on org_member_invites;
create trigger trg_org_member_invites_log after insert or update on org_member_invites
    for each row execute function log_invite_change();

call public.apply_api_policies();
