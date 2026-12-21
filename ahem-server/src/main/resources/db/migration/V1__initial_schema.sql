create table social_account (
    id uuid primary key,
    network varchar(32) not null,
    external_id varchar(255) not null,
    handle varchar(255) not null,
    display_name varchar(255),
    status varchar(32) not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    granted_scopes text,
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
    locked_until timestamptz,
    locked_by varchar(128),
    estimated_cost_usd numeric(12, 6),
    made_for_kids boolean,
    constraint fk_publication_post foreign key (post_id) references post (id),
    constraint fk_publication_account foreign key (account_id) references social_account (id)
);

create index ix_publication_status_scheduled_at on publication (status, scheduled_at);
create index ix_publication_post on publication (post_id);

create index ix_publication_locked_until on publication (locked_until)
    where status = 'PUBLISHING';

create index ix_publication_account_published_at on publication (account_id, published_at)
    where status = 'PUBLISHED';

create table publication_item (
    id uuid primary key,
    publication_id uuid not null,
    position integer not null,
    title varchar(255),
    text text not null,
    constraint fk_publication_item_publication foreign key (publication_id) references publication (id) on delete cascade,
    constraint uq_publication_item_position unique (publication_id, position) deferrable initially deferred
);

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

create table api_key (
    id uuid primary key,
    name varchar(128) not null,
    key_hash varchar(64) not null,
    prefix varchar(16) not null,
    roles varchar(128) not null,
    created_at timestamptz not null,
    last_used_at timestamptz,
    revoked_at timestamptz,
    expires_at timestamptz,
    constraint uq_api_key_key_hash unique (key_hash)
);

create table credential (
    id uuid primary key,
    account_id uuid not null,
    kind varchar(32) not null,
    ciphertext bytea not null,
    nonce bytea not null,
    key_version integer not null,
    expires_at timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    provider varchar(32) not null default 'config',
    constraint uq_credential_account_kind unique (account_id, kind),
    constraint fk_credential_account foreign key (account_id) references social_account (id) on delete cascade
);

create index ix_credential_key_version on credential (key_version);
create index ix_credential_provider_key_version on credential (provider, key_version);

create table oauth_pending (
    state varchar(128) primary key,
    network varchar(32) not null,
    pkce_verifier varchar(128) not null,
    redirect_uri varchar(2048) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null
);

create index ix_oauth_pending_expires_at on oauth_pending (expires_at);

create table media_asset (
    id uuid primary key,
    sha256 varchar(64) not null,
    original_filename varchar(512) not null,
    content_type varchar(128) not null,
    size_bytes bigint not null,
    width integer,
    height integer,
    duration_ms bigint,
    storage_path varchar(512) not null,
    created_at timestamptz not null,
    video_codec varchar(32),
    audio_codec varchar(32),
    frame_rate double precision,
    min_frame_rate double precision,
    max_frame_rate double precision,
    audio_sample_rate integer,
    audio_channels integer,
    constraint uq_media_asset_sha256 unique (sha256)
);

create table media_variant (
    asset_id uuid not null,
    variant_name varchar(32) not null,
    sha256 varchar(64) not null,
    size_bytes bigint not null,
    storage_path varchar(512) not null,
    primary key (asset_id, variant_name),
    constraint fk_media_variant_asset foreign key (asset_id) references media_asset (id) on delete cascade
);

create index ix_media_variant_sha256 on media_variant (sha256);

create table publication_item_media (
    item_id uuid not null,
    media_asset_id uuid not null,
    position integer not null,
    role varchar(32) not null,
    primary key (item_id, position),
    constraint fk_publication_item_media_item foreign key (item_id) references publication_item (id) on delete cascade,
    constraint fk_publication_item_media_asset foreign key (media_asset_id) references media_asset (id) on delete cascade
);

create index ix_publication_item_media_asset on publication_item_media (media_asset_id);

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
    reconfirmed_at timestamptz,
    constraint fk_metric_snapshot_publication foreign key (publication_id) references publication (id) on delete cascade
);

create index ix_metric_snapshot_publication_hours on metric_snapshot (publication_id, hours_after_publish);

create table x_read_cost (
    id uuid primary key,
    account_id uuid,
    publication_id uuid,
    tweet_count integer not null,
    cost_usd numeric(12, 6) not null,
    recorded_at timestamptz not null
);

create index ix_x_read_cost_recorded_at on x_read_cost (recorded_at);

create table oauth_client (
    id varchar(128) primary key,
    client_name varchar(256) not null,
    redirect_uris text not null,
    token_endpoint_auth_method varchar(32) not null,
    created_at timestamptz not null
);

create table oauth_authorization_code (
    id uuid primary key,
    code_hash varchar(64) not null,
    client_id varchar(128) not null references oauth_client (id) on delete cascade,
    redirect_uri varchar(2048) not null,
    code_challenge varchar(128) not null,
    code_challenge_method varchar(16) not null,
    resource varchar(2048),
    role varchar(32) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    consumed_at timestamptz,
    constraint uq_oauth_auth_code_hash unique (code_hash)
);

create index ix_oauth_auth_code_expires_at on oauth_authorization_code (expires_at);

create table oauth_grant (
    id uuid primary key,
    client_id varchar(128) not null,
    client_name varchar(256) not null,
    role varchar(32) not null,
    resource varchar(2048),
    created_at timestamptz not null,
    last_used_at timestamptz,
    revoked_at timestamptz,
    revocation_reason varchar(64)
);

create table oauth_token (
    id uuid primary key,
    grant_id uuid not null references oauth_grant (id) on delete cascade,
    token_hash varchar(64) not null,
    kind varchar(16) not null,
    generation integer not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    rotated_at timestamptz,
    revoked_at timestamptz,
    constraint uq_oauth_token_hash unique (token_hash)
);

create index ix_oauth_token_grant_id on oauth_token (grant_id);
create index ix_oauth_token_expires_at on oauth_token (expires_at);

create table app_user (
    id uuid primary key,
    username varchar(128) not null,
    password_hash varchar(255) not null,
    totp_secret_enc bytea,
    totp_secret_nonce bytea,
    totp_key_version integer,
    totp_enabled boolean not null default false,
    totp_last_step bigint,
    session_version integer not null default 1,
    failed_attempts integer not null default 0,
    locked_until timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    totp_provider varchar(32),
    constraint uq_app_user_username unique (username)
);

create table recovery_code (
    id uuid primary key,
    user_id uuid not null,
    code_hash varchar(255) not null,
    used_at timestamptz,
    created_at timestamptz not null,
    constraint fk_recovery_code_user foreign key (user_id) references app_user (id) on delete cascade
);

create index ix_recovery_code_user_id on recovery_code (user_id);

create table audit_event (
    id uuid primary key,
    at timestamptz not null,
    actor varchar(128) not null,
    actor_type varchar(32) not null,
    action varchar(64) not null,
    target varchar(256),
    outcome varchar(32) not null,
    client_address varchar(128)
);

create index ix_audit_event_at_id on audit_event (at desc, id desc);
