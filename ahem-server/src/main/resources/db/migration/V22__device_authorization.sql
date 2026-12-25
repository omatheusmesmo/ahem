/*
 * Device authorization grant (RFC 8628). A row has no owner while it waits for a person, so only work that crosses
 * users, or an instance administrator, can see it then.
 */
create table oauth_device_authorization (
    id uuid primary key,
    device_code_hash varchar(64) not null,
    user_code_hash varchar(64) not null,
    client_id varchar(128) not null references oauth_client (id) on delete cascade,
    scope varchar(256),
    resource varchar(2048),
    status varchar(16) not null,
    owner_user_id uuid references app_user (id),
    role varchar(32),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    interval_seconds integer not null,
    last_polled_at timestamptz,
    constraint uq_oauth_device_code_hash unique (device_code_hash),
    constraint uq_oauth_device_user_code_hash unique (user_code_hash),
    constraint ck_oauth_device_status check (status in ('PENDING', 'APPROVED', 'DENIED', 'CONSUMED'))
);

create index ix_oauth_device_expires_at on oauth_device_authorization (expires_at);
create index ix_oauth_device_client_id on oauth_device_authorization (client_id);
create index ix_oauth_device_owner on oauth_device_authorization (owner_user_id);

alter table oauth_device_authorization enable row level security;
alter table oauth_device_authorization force row level security;
create policy tenant_isolation on oauth_device_authorization
    using (owner_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
