-- Bandwidth counters are per container so replicated services do not overwrite each
-- other's cumulative counters and double-count egress.
alter table bandwidth_counters drop constraint if exists bandwidth_counters_pkey;
alter table bandwidth_counters add primary key (service_id, container_id);
