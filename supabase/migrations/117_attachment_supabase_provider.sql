-- The backend can store photos in Supabase Storage, but 026 only allowed 'local' and 's3',
-- so completing an upload with that backend failed on this constraint.
alter table attachments drop constraint attachments_storage_provider_check;
alter table attachments add constraint attachments_storage_provider_check
    check (storage_provider in ('local', 's3', 'supabase'));
