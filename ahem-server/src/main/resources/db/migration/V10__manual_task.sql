create table manual_task (
    id uuid primary key,
    publication_id uuid not null,
    kind varchar(64) not null,
    title varchar(256) not null,
    instructions text not null,
    link varchar(2048),
    status varchar(16) not null,
    created_at timestamptz not null,
    completed_at timestamptz,
    constraint fk_manual_task_publication foreign key (publication_id) references publication (id) on delete cascade,
    constraint uq_manual_task_publication_kind unique (publication_id, kind)
);

create index ix_manual_task_status_created on manual_task (status, created_at);
