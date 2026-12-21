create table app_user (
    id uuid primary key,
    username varchar(128) not null,
    password_hash varchar(255) not null,
    totp_secret_enc bytea,
    totp_secret_nonce bytea,
    totp_key_version integer,
    totp_enabled boolean not null default false,
    totp_last_step bigint,
    session_version integer not null default 1,
    failed_attempts integer not null default 0,
    locked_until timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint uq_app_user_username unique (username)
);

create table recovery_code (
    id uuid primary key,
    user_id uuid not null,
    code_hash varchar(255) not null,
    used_at timestamptz,
    created_at timestamptz not null,
    constraint fk_recovery_code_user foreign key (user_id) references app_user (id) on delete cascade
);

create index ix_recovery_code_user_id on recovery_code (user_id);

create table audit_event (
    id uuid primary key,
    at timestamptz not null,
    actor varchar(128) not null,
    actor_type varchar(32) not null,
    action varchar(64) not null,
    target varchar(256),
    outcome varchar(32) not null,
    client_address varchar(128)
);

create index ix_audit_event_at_id on audit_event (at desc, id desc);

alter table api_key add column expires_at timestamptz;
