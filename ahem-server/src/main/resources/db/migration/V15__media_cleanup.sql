alter table media_asset add column last_uploaded_at timestamptz;
update media_asset set last_uploaded_at = created_at where last_uploaded_at is null;
alter table media_asset alter column last_uploaded_at set not null;
alter table media_asset add column purged_at timestamptz;

create index ix_media_asset_unpurged on media_asset (last_uploaded_at, id) where purged_at is null;

/* Files whose row was purged and that still have to leave the disk. A row survives a stop between the two. */
create table media_file_deletion (
    storage_path varchar(512) primary key,
    owner_user_id uuid not null
);
