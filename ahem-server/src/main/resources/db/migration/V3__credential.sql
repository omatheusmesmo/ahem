create table credential (
    id uuid primary key,
    account_id uuid not null,
    kind varchar(32) not null,
    ciphertext bytea not null,
    nonce bytea not null,
    key_version integer not null,
    expires_at timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint uq_credential_account_kind unique (account_id, kind),
    constraint fk_credential_account foreign key (account_id) references social_account (id) on delete cascade
);

create index ix_credential_key_version on credential (key_version);
