-- 131_org_member_invites_owner_write.sql
-- 087 let only organization owners write org_member_invites. 118 then dropped and regenerated the
-- *_api_* policies of every table with organization_id and a nullable farm_id, which includes this
-- one, so any member with field_operator rank could create, change or delete an invite under
-- bumi_api, including an invite with the owner role. Restore the 087 policies.
-- apply_api_policies() as redefined by 121 only adds missing policies, so these stay in place.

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
