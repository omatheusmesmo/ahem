create table user_network_app (
    id uuid primary key,
    owner_user_id uuid not null references app_user (id) on delete cascade,
    network varchar(32) not null,
    client_id varchar(512) not null,
    provider varchar(32) not null,
    secret_ciphertext bytea not null,
    secret_nonce bytea not null,
    key_version integer not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint uq_user_network_app_owner_network unique (owner_user_id, network),
    constraint uq_user_network_app_id_owner unique (id, owner_user_id)
);

alter table social_account add column network_app_id uuid;
alter table social_account add constraint fk_social_account_network_app
    foreign key (network_app_id, owner_user_id) references user_network_app (id, owner_user_id);
create index ix_social_account_network_app on social_account (network_app_id);

alter table oauth_pending add column network_app_id uuid references user_network_app (id) on delete cascade;
