create table user_limit (
    owner_user_id uuid primary key references app_user (id) on delete cascade,
    media_bytes bigint,
    accounts integer,
    publications_per_day integer,
    updated_at timestamptz not null,
    constraint ck_user_limit_not_negative check (media_bytes >= 0 and accounts >= 0 and publications_per_day >= 0)
);
