-- Google OAuth identities. Only the stable Google subject and profile fields are stored;
-- access tokens are used once for userinfo and then discarded.
create table if not exists user_google (
    user_id uuid primary key references users(id) on delete cascade,
    google_subject text not null unique,
    email text not null,
    name text,
    avatar_url text,
    connected_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
