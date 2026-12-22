create table web_session (
    id uuid primary key,
    token_hash varchar(64) not null,
    user_id uuid not null references app_user (id) on delete cascade,
    session_version integer not null,
    created_at timestamptz not null,
    last_seen_at timestamptz not null,
    expires_at timestamptz not null,
    sign_in_address varchar(64) not null,
    last_seen_address varchar(64) not null,
    user_agent varchar(200),
    step_up_at timestamptz,
    step_up_address varchar(64),
    revoked_at timestamptz,
    constraint uq_web_session_token_hash unique (token_hash)
);
create index ix_web_session_user on web_session (user_id, last_seen_at desc);
create index ix_web_session_expires_at on web_session (expires_at);
create index ix_web_session_revoked_at on web_session (revoked_at) where revoked_at is not null;
