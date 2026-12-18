create table kit_import_link (
    id uuid primary key,
    series_id uuid not null references series (id),
    post_kit_folder varchar(255) not null,
    publication_kit_folder varchar(255) not null,
    post_id uuid not null references post (id),
    publication_id uuid not null references publication (id),
    constraint uq_kit_import_publication unique (series_id, post_kit_folder, publication_kit_folder)
);

create index ix_kit_import_post on kit_import_link (post_id);
create index ix_kit_import_publication on kit_import_link (publication_id);
