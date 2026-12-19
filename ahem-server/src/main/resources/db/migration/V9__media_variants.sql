create table media_variant (
    asset_id uuid not null,
    variant_name varchar(32) not null,
    sha256 varchar(64) not null,
    size_bytes bigint not null,
    storage_path varchar(512) not null,
    primary key (asset_id, variant_name),
    constraint fk_media_variant_asset foreign key (asset_id) references media_asset (id) on delete cascade
);

create index ix_media_variant_sha256 on media_variant (sha256);
