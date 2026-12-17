create table social_account (
    id uuid primary key,
    network varchar(32) not null,
    external_id varchar(255) not null,
    handle varchar(255) not null,
    display_name varchar(255),
    status varchar(32) not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint uq_social_account_network_external_id unique (network, external_id)
);

create table series (
    id uuid primary key,
    slug varchar(128) not null,
    title varchar(255) not null,
    timezone varchar(64) not null default 'America/Sao_Paulo',
    constraint uq_series_slug unique (slug)
);

create table post (
    id uuid primary key,
    series_id uuid not null,
    ordinal integer not null,
    slug varchar(128) not null,
    title varchar(255) not null,
    planned_date date,
    constraint fk_post_series foreign key (series_id) references series (id),
    constraint uq_post_series_ordinal unique (series_id, ordinal)
);

create table publication (
    id uuid primary key,
    post_id uuid,
    account_id uuid not null,
    network varchar(32) not null,
    format varchar(32) not null,
    status varchar(32) not null,
    scheduled_at timestamptz,
    approved_at timestamptz,
    published_at timestamptz,
    external_id varchar(255),
    permalink varchar(2048),
    failure_reason text,
    ai_generated boolean not null default false,
    version bigint not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint fk_publication_post foreign key (post_id) references post (id),
    constraint fk_publication_account foreign key (account_id) references social_account (id)
);

create index ix_publication_status_scheduled_at on publication (status, scheduled_at);
create index ix_publication_post on publication (post_id);

create table publication_item (
    id uuid primary key,
    publication_id uuid not null,
    position integer not null,
    title varchar(255),
    text text not null,
    constraint fk_publication_item_publication foreign key (publication_id) references publication (id) on delete cascade,
    constraint uq_publication_item_position unique (publication_id, position) deferrable initially deferred
);
