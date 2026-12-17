create table media_asset (
    id uuid primary key,
    sha256 varchar(64) not null,
    original_filename varchar(512) not null,
    content_type varchar(128) not null,
    size_bytes bigint not null,
    width integer,
    height integer,
    duration_ms bigint,
    storage_path varchar(512) not null,
    created_at timestamptz not null,
    constraint uq_media_asset_sha256 unique (sha256)
);

create table publication_item_media (
    item_id uuid not null,
    media_asset_id uuid not null,
    position integer not null,
    role varchar(32) not null,
    primary key (item_id, position),
    constraint fk_publication_item_media_item foreign key (item_id) references publication_item (id) on delete cascade,
    constraint fk_publication_item_media_asset foreign key (media_asset_id) references media_asset (id) on delete cascade
);

create index ix_publication_item_media_asset on publication_item_media (media_asset_id);
