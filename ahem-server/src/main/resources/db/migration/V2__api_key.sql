create table api_key (
    id uuid primary key,
    name varchar(128) not null,
    key_hash varchar(64) not null,
    prefix varchar(16) not null,
    roles varchar(128) not null,
    created_at timestamptz not null,
    last_used_at timestamptz,
    revoked_at timestamptz,
    constraint uq_api_key_key_hash unique (key_hash)
);
