-- Email verification for self-service accounts. Existing users are grandfathered.
alter table users add column if not exists email_verified_at timestamptz;

update users set email_verified_at = created_at where email_verified_at is null;

create table if not exists email_verifications (
    id uuid primary key,
    user_id uuid not null references users(id) on delete cascade,
    email text not null,
    token_hash text not null unique,
    expires_at timestamptz not null,
    used_at timestamptz,
    created_at timestamptz not null default now()
);

create index if not exists idx_email_verifications_user on email_verifications (user_id);
