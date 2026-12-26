alter table equipment
    add column service_interval_hours numeric(10,1),
    add column service_interval_days integer,
    add column service_baseline_at timestamptz,
    add column service_baseline_hours numeric(10,1),
    add constraint equipment_service_interval_positive check (
        (service_interval_hours is null or service_interval_hours > 0)
        and (service_interval_days is null or service_interval_days > 0)
        and (service_baseline_hours is null or service_baseline_hours >= 0)
    ),
    add constraint equipment_service_interval_single_cadence check (
        service_interval_hours is null or service_interval_days is null
    ),
    add constraint equipment_service_interval_has_baseline check (
        (service_interval_hours is null and service_interval_days is null)
        or (
            service_baseline_at is not null
            and (service_interval_hours is null or service_baseline_hours is not null)
        )
    );
