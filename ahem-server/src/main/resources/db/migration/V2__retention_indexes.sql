create index ix_oauth_client_created_at on oauth_client (created_at);
create index ix_oauth_grant_client_id on oauth_grant (client_id);
create index ix_oauth_grant_revoked_at on oauth_grant (revoked_at) where revoked_at is not null;
create index ix_oauth_grant_idle_since on oauth_grant ((coalesce(last_used_at, created_at))) where revoked_at is null;
create index ix_oauth_auth_code_client_id on oauth_authorization_code (client_id);
