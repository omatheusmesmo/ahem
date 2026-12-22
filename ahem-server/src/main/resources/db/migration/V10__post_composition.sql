create table post_composition (
    post_id uuid primary key,
    title varchar(255),
    body text not null,
    ai_generated boolean not null,
    revision bigint not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint fk_post_composition_post foreign key (post_id) references post (id) on delete cascade
);

create table post_composition_media (
    post_id uuid not null,
    position integer not null,
    media_asset_id uuid not null,
    primary key (post_id, position),
    constraint fk_post_composition_media_composition
        foreign key (post_id) references post_composition (post_id) on delete cascade,
    constraint fk_post_composition_media_asset
        foreign key (media_asset_id) references media_asset (id) on delete cascade
);
create index ix_post_composition_media_asset on post_composition_media (media_asset_id);

create table post_composition_target (
    id uuid primary key,
    post_id uuid not null,
    account_id uuid not null,
    position integer not null,
    format varchar(32),
    scheduled_at timestamptz,
    single_post boolean not null,
    made_for_kids boolean,
    override_title varchar(255),
    override_text text,
    media_overridden boolean not null,
    constraint fk_post_composition_target_composition
        foreign key (post_id) references post_composition (post_id) on delete cascade,
    constraint fk_post_composition_target_account
        foreign key (account_id) references social_account (id) on delete cascade,
    constraint uq_post_composition_target_account unique (post_id, account_id) deferrable initially deferred
);
create index ix_post_composition_target_account on post_composition_target (account_id);

create table post_composition_target_media (
    target_id uuid not null,
    position integer not null,
    media_asset_id uuid not null,
    primary key (target_id, position),
    constraint fk_post_composition_target_media_target
        foreign key (target_id) references post_composition_target (id) on delete cascade,
    constraint fk_post_composition_target_media_asset
        foreign key (media_asset_id) references media_asset (id) on delete cascade
);
create index ix_post_composition_target_media_asset on post_composition_target_media (media_asset_id);

create table post_composition_target_item (
    id uuid primary key,
    target_id uuid not null,
    position integer not null,
    title varchar(255),
    text text not null,
    alt_text varchar(1000),
    constraint fk_post_composition_target_item_target
        foreign key (target_id) references post_composition_target (id) on delete cascade,
    constraint uq_post_composition_target_item unique (target_id, position)
);

create table post_composition_target_item_media (
    item_id uuid not null,
    position integer not null,
    media_asset_id uuid not null,
    role varchar(32) not null,
    alt_text varchar(1000),
    primary key (item_id, position),
    constraint fk_post_composition_target_item_media_item
        foreign key (item_id) references post_composition_target_item (id) on delete cascade,
    constraint fk_post_composition_target_item_media_asset
        foreign key (media_asset_id) references media_asset (id) on delete cascade
);
create index ix_post_composition_target_item_media_asset on post_composition_target_item_media (media_asset_id);

alter table publication add column composition_revision bigint;
alter table publication add column customized boolean not null default false;
create unique index uq_publication_composed_account on publication (post_id, account_id)
    where composition_revision is not null;
