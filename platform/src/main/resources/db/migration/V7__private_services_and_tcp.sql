-- Private services stay on the shared runtime network but get no public HTTP route.
alter table services add column is_private boolean not null default false;

-- Optional host TCP port for services such as Postgres/MySQL (and raw TCP apps).
-- Null means no host port is published.
alter table services add column public_port integer;

create unique index uq_services_public_port on services(public_port) where public_port is not null;
