create table metric_snapshot (
    id uuid primary key,
    publication_id uuid not null,
    captured_at timestamptz not null,
    hours_after_publish integer,
    impressions bigint,
    likes bigint,
    comments bigint,
    reposts bigint,
    saves bigint,
    profile_visits bigint,
    follows bigint,
    link_clicks bigint,
    video_views bigint,
    avg_watch_seconds numeric(12, 2),
    source varchar(32) not null,
    note text,
    constraint fk_metric_snapshot_publication foreign key (publication_id) references publication (id) on delete cascade
);

create index ix_metric_snapshot_publication_hours on metric_snapshot (publication_id, hours_after_publish);
