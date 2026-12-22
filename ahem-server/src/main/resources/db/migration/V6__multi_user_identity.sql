alter table app_user add column display_name varchar(255);
alter table app_user add column email varchar(320);
alter table app_user add column instance_role varchar(32);
alter table app_user add column role_ceiling varchar(32);
alter table app_user add column status varchar(32);
alter table app_user add column disabled_at timestamptz;

update app_user set instance_role = 'USER', role_ceiling = 'APPROVER', status = 'ACTIVE'
where instance_role is null;

update app_user set instance_role = 'INSTANCE_ADMIN'
where id = (select id from app_user order by created_at, id limit 1);

insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts, created_at,
    updated_at, instance_role, role_ceiling, status)
select gen_random_uuid(), 'admin', '!', false, 1, 0, now(), now(), 'INSTANCE_ADMIN', 'APPROVER', 'ACTIVE'
where not exists (select 1 from app_user)
  and (exists (select 1 from api_key)
    or exists (select 1 from oauth_grant)
    or exists (select 1 from oauth_authorization_code));

alter table app_user alter column instance_role set not null;
alter table app_user alter column role_ceiling set not null;
alter table app_user alter column status set not null;
alter table app_user add constraint ck_app_user_instance_role check (instance_role in ('USER', 'INSTANCE_ADMIN'));
alter table app_user add constraint ck_app_user_role_ceiling check (role_ceiling in ('READER', 'EDITOR', 'APPROVER'));
alter table app_user add constraint ck_app_user_status check (status in ('ACTIVE', 'DISABLED'));
create unique index uq_app_user_email_ci on app_user (lower(email));
create unique index uq_app_user_username_ci on app_user (lower(username));

alter table api_key add column owner_user_id uuid references app_user (id);
update api_key set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
alter table api_key alter column owner_user_id set not null;
create index ix_api_key_owner on api_key (owner_user_id, created_at);

alter table oauth_grant add column owner_user_id uuid references app_user (id);
update oauth_grant set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
alter table oauth_grant alter column owner_user_id set not null;
create index ix_oauth_grant_owner on oauth_grant (owner_user_id, created_at);

alter table oauth_authorization_code add column owner_user_id uuid references app_user (id);
update oauth_authorization_code set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
alter table oauth_authorization_code alter column owner_user_id set not null;

create table user_invitation (
    id uuid primary key,
    email varchar(320) not null,
    role_ceiling varchar(32) not null,
    token_hash varchar(64) not null,
    created_by uuid not null references app_user (id),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    accepted_at timestamptz,
    accepted_user_id uuid,
    revoked_at timestamptz,
    constraint uq_user_invitation_token_hash unique (token_hash),
    constraint ck_user_invitation_role_ceiling check (role_ceiling in ('READER', 'EDITOR', 'APPROVER'))
);
create index ix_user_invitation_email on user_invitation (lower(email));
create index ix_user_invitation_created_at on user_invitation (created_at);
create index ix_user_invitation_expires_at on user_invitation (expires_at);

alter table audit_event add column actor_user_id uuid;
