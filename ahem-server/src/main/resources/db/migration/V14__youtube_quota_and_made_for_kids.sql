alter table publication
    add column made_for_kids boolean;

create table youtube_quota_usage (
    id uuid primary key,
    account_id uuid not null,
    quota_date date not null,
    bucket varchar(16) not null,
    units_used integer not null,
    updated_at timestamptz not null,
    constraint fk_youtube_quota_account foreign key (account_id) references social_account (id) on delete cascade,
    constraint uq_youtube_quota_account_date_bucket unique (account_id, quota_date, bucket)
);
