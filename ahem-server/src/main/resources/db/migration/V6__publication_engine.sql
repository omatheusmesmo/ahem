alter table publication
    add column locked_until timestamptz,
    add column locked_by varchar(128);

create index ix_publication_locked_until on publication (locked_until)
    where status = 'PUBLISHING';

create index ix_publication_account_published_at on publication (account_id, published_at)
    where status = 'PUBLISHED';

create table publication_step (
    id uuid primary key,
    publication_id uuid not null,
    position integer not null,
    action varchar(64) not null,
    status varchar(32) not null,
    external_ref varchar(512),
    state text,
    attempts integer not null default 0,
    wait_count integer not null default 0,
    next_attempt_at timestamptz,
    last_error text,
    updated_at timestamptz not null,
    constraint fk_publication_step_publication foreign key (publication_id) references publication (id) on delete cascade,
    constraint uq_publication_step_position unique (publication_id, position)
);

create index ix_publication_step_pub_status on publication_step (publication_id, status, next_attempt_at);
