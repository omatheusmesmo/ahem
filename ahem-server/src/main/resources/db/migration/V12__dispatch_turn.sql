create table dispatch_turn (
    owner_user_id uuid primary key references app_user (id) on delete cascade,
    served bigint not null
);
