-- Auto-deploy on push: a per-service toggle, a webhook signing secret, and the last
-- commit SHA we already deployed (used by the webhook dedupe and the poller fallback).
alter table services
    add column auto_deploy boolean not null default false,
    add column webhook_secret text,
    add column last_commit_sha text;
