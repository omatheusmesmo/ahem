create table user_settings (
    owner_user_id uuid primary key references app_user (id) on delete cascade,
    x_monthly_budget_usd numeric(12, 4),
    webhook_provider varchar(32),
    webhook_ciphertext bytea,
    webhook_nonce bytea,
    webhook_key_version integer,
    updated_at timestamptz not null
);
