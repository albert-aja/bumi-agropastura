-- Migration 123 replaced the read policy of lvs_vaccination_animals with one for bumi_api only, so a signed-in user
-- reading directly saw no rows, unlike on lvs_vaccinations. Read access follows the parent shot again, for every role.
drop policy if exists lvs_vaccination_animals_api_sel on public.lvs_vaccination_animals;
create policy lvs_vaccination_animals_sel on public.lvs_vaccination_animals
    for select
    using (exists (
        select 1 from public.lvs_vaccinations v
         where v.id = lvs_vaccination_animals.vaccination_id
           and auth_has_farm_role_or_specialist(v.farm_id, 'field_operator', array['vet'], 'livestock')
    ));
