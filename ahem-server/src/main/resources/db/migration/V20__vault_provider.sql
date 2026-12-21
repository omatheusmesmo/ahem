alter table credential add column provider varchar(32) not null default 'config';

create index ix_credential_provider_key_version on credential (provider, key_version);

alter table app_user add column totp_provider varchar(32);

update app_user set totp_provider = 'config' where totp_secret_enc is not null and totp_provider is null;
