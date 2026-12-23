create table passkey_credential (
    id uuid primary key,
    user_id uuid not null,
    credential_id varchar(1364) not null,
    aaguid uuid not null,
    public_key text not null,
    algorithm bigint not null,
    signature_counter bigint not null,
    label varchar(64) not null,
    relying_party_id varchar(253) not null,
    transports varchar(64) not null,
    created_at timestamptz not null,
    last_used_at timestamptz,
    constraint uq_passkey_credential_credential_id unique (credential_id),
    constraint fk_passkey_credential_user foreign key (user_id) references app_user (id) on delete cascade,
    constraint ck_passkey_credential_counter check (signature_counter >= 0),
    constraint ck_passkey_credential_label check (label <> '')
);
create index ix_passkey_credential_user on passkey_credential (user_id, created_at, id);

create table passkey_ceremony (
    id uuid primary key,
    user_id uuid not null,
    ceremony_type varchar(32) not null,
    challenge_hash varchar(64) not null,
    expires_at timestamptz not null,
    used_at timestamptz,
    constraint uq_passkey_ceremony_challenge_hash unique (challenge_hash),
    constraint fk_passkey_ceremony_user foreign key (user_id) references app_user (id) on delete cascade,
    constraint ck_passkey_ceremony_type check (ceremony_type in ('REGISTRATION', 'ASSERTION'))
);
create index ix_passkey_ceremony_user on passkey_ceremony (user_id);
create index ix_passkey_ceremony_expires_at on passkey_ceremony (expires_at);
