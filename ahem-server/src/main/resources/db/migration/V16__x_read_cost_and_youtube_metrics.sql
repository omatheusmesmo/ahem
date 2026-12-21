alter table social_account
    add column granted_scopes text;

alter table metric_snapshot
    add column reconfirmed_at timestamptz;

create table x_read_cost (
    id uuid primary key,
    account_id uuid,
    publication_id uuid,
    tweet_count integer not null,
    cost_usd numeric(12, 6) not null,
    recorded_at timestamptz not null
);

create index ix_x_read_cost_recorded_at on x_read_cost (recorded_at);
