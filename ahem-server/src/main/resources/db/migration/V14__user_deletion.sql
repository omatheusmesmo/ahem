alter table app_user drop constraint ck_app_user_status;
alter table app_user add constraint ck_app_user_status check (status in ('ACTIVE', 'DISABLED', 'DELETING'));
