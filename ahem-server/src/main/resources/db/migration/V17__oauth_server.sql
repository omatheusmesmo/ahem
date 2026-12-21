create table oauth_client (
    id varchar(128) primary key,
    client_name varchar(256) not null,
    redirect_uris text not null,
    token_endpoint_auth_method varchar(32) not null,
    created_at timestamptz not null
);

create table oauth_authorization_code (
    id uuid primary key,
    code_hash varchar(64) not null,
    client_id varchar(128) not null references oauth_client (id) on delete cascade,
    redirect_uri varchar(2048) not null,
    code_challenge varchar(128) not null,
    code_challenge_method varchar(16) not null,
    resource varchar(2048),
    role varchar(32) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    consumed_at timestamptz,
    constraint uq_oauth_auth_code_hash unique (code_hash)
);

create index ix_oauth_auth_code_expires_at on oauth_authorization_code (expires_at);

create table oauth_grant (
    id uuid primary key,
    client_id varchar(128) not null,
    client_name varchar(256) not null,
    role varchar(32) not null,
    resource varchar(2048),
    created_at timestamptz not null,
    last_used_at timestamptz,
    revoked_at timestamptz,
    revocation_reason varchar(64)
);

create table oauth_token (
    id uuid primary key,
    grant_id uuid not null references oauth_grant (id) on delete cascade,
    token_hash varchar(64) not null,
    kind varchar(16) not null,
    generation integer not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    rotated_at timestamptz,
    revoked_at timestamptz,
    constraint uq_oauth_token_hash unique (token_hash)
);

create index ix_oauth_token_grant_id on oauth_token (grant_id);
create index ix_oauth_token_expires_at on oauth_token (expires_at);
