-- =====================================================================
-- 166_device_attachment_pins.sql
-- Nullable stationary install pin coordinates + landmark note on
-- device_attachments so moving a sensor preserves historical pin intervals.
-- device_positions remains strictly append-only with zero mutation.
-- =====================================================================

alter table device_attachments
    add column install_lat double precision,
    add column install_lon double precision,
    add column landmark_note text;

alter table device_attachments
    add constraint ck_device_attachments_pin_pair check (
        (install_lat is null and install_lon is null)
        or (install_lat is not null and install_lon is not null)
    ),
    add constraint ck_device_attachments_pin_lat check (
        install_lat is null or install_lat between -90 and 90
    ),
    add constraint ck_device_attachments_pin_lon check (
        install_lon is null or install_lon between -180 and 180
    ),
    add constraint ck_device_attachments_landmark_len check (
        landmark_note is null or length(btrim(landmark_note)) between 1 and 200
    );

call public.apply_api_policies();
