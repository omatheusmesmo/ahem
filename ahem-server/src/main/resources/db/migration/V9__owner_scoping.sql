insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts, created_at,
    updated_at, instance_role, role_ceiling, status)
select gen_random_uuid(), 'admin', '!', false, 1, 0, now(), now(), 'INSTANCE_ADMIN', 'APPROVER', 'ACTIVE'
where not exists (select 1 from app_user)
  and (exists (select 1 from series)
    or exists (select 1 from publication)
    or exists (select 1 from media_asset));

alter table series add column owner_user_id uuid references app_user (id);
alter table publication add column owner_user_id uuid references app_user (id);
alter table media_asset add column owner_user_id uuid references app_user (id);
alter table manual_task add column owner_user_id uuid references app_user (id);
alter table metric_snapshot add column owner_user_id uuid references app_user (id);

update series set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
update publication set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
update media_asset set owner_user_id =
    (select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)
where owner_user_id is null;
update manual_task set owner_user_id =
    (select p.owner_user_id from publication p where p.id = manual_task.publication_id)
where owner_user_id is null;
update metric_snapshot set owner_user_id =
    (select p.owner_user_id from publication p where p.id = metric_snapshot.publication_id)
where owner_user_id is null;

alter table series alter column owner_user_id set not null;
alter table publication alter column owner_user_id set not null;
alter table media_asset alter column owner_user_id set not null;
alter table manual_task alter column owner_user_id set not null;
alter table metric_snapshot alter column owner_user_id set not null;

alter table series drop constraint uq_series_slug;
alter table series add constraint uq_series_owner_slug unique (owner_user_id, slug);

alter table media_asset drop constraint uq_media_asset_sha256;
alter table media_asset add constraint uq_media_asset_owner_sha256 unique (owner_user_id, sha256);
create index ix_media_asset_sha256 on media_asset (sha256);
create index ix_media_asset_owner_created on media_asset (owner_user_id, created_at desc);

create index ix_publication_owner_status_scheduled_at on publication (owner_user_id, status, scheduled_at);
create index ix_publication_owner_created on publication (owner_user_id, created_at desc, id desc);
alter table publication add constraint uq_publication_id_owner unique (id, owner_user_id);

alter table manual_task drop constraint fk_manual_task_publication;
alter table manual_task add constraint fk_manual_task_publication
    foreign key (publication_id, owner_user_id) references publication (id, owner_user_id) on delete cascade;
create index ix_manual_task_owner_status_created on manual_task (owner_user_id, status, created_at);

alter table metric_snapshot drop constraint fk_metric_snapshot_publication;
alter table metric_snapshot add constraint fk_metric_snapshot_publication
    foreign key (publication_id, owner_user_id) references publication (id, owner_user_id) on delete cascade;
