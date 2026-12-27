-- Palms planted on a block, for palms per hectare and yield per palm. Null = not counted yet.
alter table blocks add column palm_count integer constraint ck_blocks_palm_count check (palm_count > 0);

