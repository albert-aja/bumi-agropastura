package com.bumi.agropastura.lineage;

/** The kinds of cohort that can have a lineage, and where each one is stored and gated. */
public enum CohortType {
    animal_group("animal_groups t", "t.code", "null::uuid", "t.placed_on", "source_group_id",
            "livestock", "livestock"),
    aqua_cohort("aqua_cohorts t", "t.code", "t.aqua_profile_version_id", "t.start_date", null,
            "aquaculture", "aquaculture"),
    crop_batch("batches t join zones z on z.id = t.zone_id", "z.code", "t.crop_profile_version_id", "t.start_date",
            "source_batch_id", "crop", "crop_plantation"),
    nursery_batch("nursery_batches t", "t.batch_code", "null::uuid", "t.sown_on", null,
            "crop", "crop_plantation"),
    bioconversion_batch("bioconversion_batches t", "t.batch_code", "t.profile_version_id", "t.started_on", null,
            "bioconversion", "bioconversion_substrate");

    final String from;
    final String codeColumn;
    final String versionColumn;
    final String startedColumn;
    /** The trace_lots column that points back at this kind, or null when none does. */
    final String traceColumn;
    final String scope;
    final String module;

    CohortType(String from, String codeColumn, String versionColumn, String startedColumn, String traceColumn,
               String scope, String module) {
        this.from = from;
        this.codeColumn = codeColumn;
        this.versionColumn = versionColumn;
        this.startedColumn = startedColumn;
        this.traceColumn = traceColumn;
        this.scope = scope;
        this.module = module;
    }
}
