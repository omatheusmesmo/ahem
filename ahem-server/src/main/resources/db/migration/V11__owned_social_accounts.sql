insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts, created_at,
    updated_at, instance_role, role_ceiling, status)
select gen_random_uuid(), 'admin', '!', false, 1, 0, now(), now(), 'INSTANCE_ADMIN', 'APPROVER', 'ACTIVE'
where not exists (select 1 from app_user)
  and (exists (select 1 from social_account)
    or exists (select 1 from oauth_pending));

alter table social_account add column owner_user_id uuid references app_user (id);
alter table oauth_pending add column owner_user_id uuid references app_user (id) on delete cascade;
alter table oauth_pending add column web_session boolean not null default false;
alter table credential add column owner_user_id uuid;
alter table credential add column aad_version integer not null default 1;

update social_account set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
update oauth_pending set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
update credential set owner_user_id =
    (select a.owner_user_id from social_account a where a.id = credential.account_id)
where owner_user_id is null;

alter table social_account alter column owner_user_id set not null;
alter table oauth_pending alter column owner_user_id set not null;
alter table credential alter column owner_user_id set not null;

alter table social_account drop constraint uq_social_account_network_external_id;
alter table social_account add constraint uq_social_account_owner_network_external_id
    unique (owner_user_id, network, external_id);
alter table social_account add constraint uq_social_account_id_owner unique (id, owner_user_id);
create index ix_social_account_network_external_id on social_account (network, external_id);

alter table credential drop constraint fk_credential_account;
alter table credential add constraint fk_credential_account
    foreign key (account_id, owner_user_id) references social_account (id, owner_user_id) on delete cascade;
