create table oauth_pending (
    state varchar(128) primary key,
    network varchar(32) not null,
    pkce_verifier varchar(128) not null,
    redirect_uri varchar(2048) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null
);

create index ix_oauth_pending_expires_at on oauth_pending (expires_at);
