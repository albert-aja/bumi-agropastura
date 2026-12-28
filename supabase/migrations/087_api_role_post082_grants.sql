-- 087_api_role_post082_grants.sql
-- 083-086 run after 082, so their new tables (org_member_invites, org_settings, shift_handovers)
-- had no grants or write policies for bumi_api.
-- The write policies are made here first because the general rule in apply_api_policies()
-- (field_operator of the organization) is wider than these tables need.
-- The procedure then adds only what is still missing and the grants.

drop policy if exists org_member_invites_api_ins on org_member_invites;
create policy org_member_invites_api_ins on org_member_invites
    for insert to bumi_api
    with check (auth_has_org_role(organization_id, 'owner'));

drop policy if exists org_member_invites_api_upd on org_member_invites;
create policy org_member_invites_api_upd on org_member_invites
    for update to bumi_api
    using (auth_has_org_role(organization_id, 'owner'))
    with check (auth_has_org_role(organization_id, 'owner'));

-- Invites are revoked, never deleted.
drop policy if exists org_member_invites_api_del on org_member_invites;
create policy org_member_invites_api_del on org_member_invites
    for delete to bumi_api
    using (false);

drop policy if exists org_settings_api_ins on org_settings;
create policy org_settings_api_ins on org_settings
    for insert to bumi_api
    with check (auth_has_org_role(organization_id, 'manager'));

drop policy if exists org_settings_api_upd on org_settings;
create policy org_settings_api_upd on org_settings
    for update to bumi_api
    using (auth_has_org_role(organization_id, 'manager'))
    with check (auth_has_org_role(organization_id, 'manager'));

drop policy if exists org_settings_api_del on org_settings;
create policy org_settings_api_del on org_settings
    for delete to bumi_api
    using (false);

-- The handover log is append-only (trg_shift_handovers_immutable).
drop policy if exists shift_handovers_api_upd on shift_handovers;
create policy shift_handovers_api_upd on shift_handovers
    for update to bumi_api
    using (false);

drop policy if exists shift_handovers_api_del on shift_handovers;
create policy shift_handovers_api_del on shift_handovers
    for delete to bumi_api
    using (false);

-- Rows the server writes on behalf of any farm member (lots from harvests and collections,
-- alert openings and closings, recalculation jobs) and member lists it reads for them.
-- Java checks the role and scope of the request; these hold for bumi_api only.
drop policy if exists trace_lots_api_ins on trace_lots;
create policy trace_lots_api_ins on trace_lots
    for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists alert_transitions_api_ins on alert_transitions;
create policy alert_transitions_api_ins on alert_transitions
    for insert to bumi_api
    with check (exists (select 1 from anomaly_alerts a
                        where a.id = alert_id and auth_has_farm_role(a.farm_id, 'field_operator')));

drop policy if exists alert_transitions_api_sel on alert_transitions;
create policy alert_transitions_api_sel on alert_transitions
    for select to bumi_api
    using (exists (select 1 from anomaly_alerts a
                   where a.id = alert_id and auth_has_farm_role(a.farm_id, 'field_operator')));

drop policy if exists calc_jobs_api_sel on calc_jobs;
create policy calc_jobs_api_sel on calc_jobs
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists organization_memberships_api_sel on organization_memberships;
create policy organization_memberships_api_sel on organization_memberships
    for select to bumi_api
    using (auth_has_org_role(organization_id, 'field_operator'));

drop policy if exists farm_memberships_api_sel on farm_memberships;
create policy farm_memberships_api_sel on farm_memberships
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists trace_lot_edges_api_ins on trace_lot_edges;
create policy trace_lot_edges_api_ins on trace_lot_edges
    for insert to bumi_api
    with check (auth_has_farm_role(farm_id, 'field_operator'));

-- Block profiles are edited by supervisors; a gauge entered by hand replaces an imported value.
-- Without these the update would silently match no row.
drop policy if exists blocks_api_upd on blocks;
create policy blocks_api_upd on blocks
    for update to bumi_api
    using (auth_has_farm_role(farm_id, 'supervisor'))
    with check (auth_has_farm_role(farm_id, 'supervisor'));

drop policy if exists field_readings_api_upd on field_readings;
create policy field_readings_api_upd on field_readings
    for update to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'))
    with check (auth_has_farm_role(farm_id, 'field_operator'));

-- Harvest results are hidden from operators by the API itself; the server still has to read them
-- when an operator records a harvest (duplicate ids and ticket numbers, follow-up jobs).
drop policy if exists calculation_runs_api_sel on calculation_runs;
create policy calculation_runs_api_sel on calculation_runs
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists calculation_results_api_sel on calculation_results;
create policy calculation_results_api_sel on calculation_results
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists harvest_settings_api_sel on harvest_settings;
create policy harvest_settings_api_sel on harvest_settings
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists harvest_write_offs_api_sel on harvest_write_offs;
create policy harvest_write_offs_api_sel on harvest_write_offs
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists mill_tickets_api_sel on mill_tickets;
create policy mill_tickets_api_sel on mill_tickets
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists mill_ticket_gradings_api_sel on mill_ticket_gradings;
create policy mill_ticket_gradings_api_sel on mill_ticket_gradings
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

drop policy if exists com_weighbridge_tickets_api_sel on com_weighbridge_tickets;
create policy com_weighbridge_tickets_api_sel on com_weighbridge_tickets
    for select to bumi_api
    using (auth_has_farm_role(farm_id, 'field_operator'));

call public.apply_api_policies();
