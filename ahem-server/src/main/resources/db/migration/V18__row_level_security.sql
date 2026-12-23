/*
 * Row level security, the second layer behind the owner filters of the application. The server writes three
 * settings at the start of every transaction: the user it acts for, whether that user administers the instance,
 * and whether the work was declared to cross users. A transaction without any of them sees no user owned row.
 * Writes are held to the same rule as reads. Forced, so that a single role that owns the tables is covered too;
 * superusers and BYPASSRLS roles are never subject to policies.
 */
create function ahem_current_user_id() returns uuid
    language sql stable
    return nullif(current_setting('ahem.user_id', true), '')::uuid;

create function ahem_across_owners() returns boolean
    language sql stable
    return coalesce(current_setting('ahem.across_owners', true), '') = 'on';

create function ahem_instance_admin() returns boolean
    language sql stable
    return coalesce(current_setting('ahem.instance_admin', true), '') = 'on';

/* Content: only the owner, and work that crosses users. An instance administrator has no way in. */
alter table social_account enable row level security;
alter table social_account force row level security;
create policy tenant_isolation on social_account
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table credential enable row level security;
alter table credential force row level security;
create policy tenant_isolation on credential
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table oauth_pending enable row level security;
alter table oauth_pending force row level security;
create policy tenant_isolation on oauth_pending
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table user_network_app enable row level security;
alter table user_network_app force row level security;
create policy tenant_isolation on user_network_app
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table user_settings enable row level security;
alter table user_settings force row level security;
create policy tenant_isolation on user_settings
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table series enable row level security;
alter table series force row level security;
create policy tenant_isolation on series
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table publication enable row level security;
alter table publication force row level security;
create policy tenant_isolation on publication
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table media_asset enable row level security;
alter table media_asset force row level security;
create policy tenant_isolation on media_asset
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table manual_task enable row level security;
alter table manual_task force row level security;
create policy tenant_isolation on manual_task
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table metric_snapshot enable row level security;
alter table metric_snapshot force row level security;
create policy tenant_isolation on metric_snapshot
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table dispatch_turn enable row level security;
alter table dispatch_turn force row level security;
create policy tenant_isolation on dispatch_turn
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));

alter table media_file_deletion enable row level security;
alter table media_file_deletion force row level security;
create policy tenant_isolation on media_file_deletion
    using (owner_user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));

/* Passkeys sign their owner in: nothing an instance administrator does acts on the passkeys of another user. */
alter table passkey_credential enable row level security;
alter table passkey_credential force row level security;
create policy tenant_isolation on passkey_credential
    using (user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));
alter table passkey_ceremony enable row level security;
alter table passkey_ceremony force row level security;
create policy tenant_isolation on passkey_ceremony
    using (user_id = (select ahem_current_user_id()) or (select ahem_across_owners()));

/* Rows that belong to a user through their parent. The policy of the parent applies inside the subquery. */
alter table post enable row level security;
alter table post force row level security;
create policy tenant_isolation on post
    using ((select ahem_across_owners())
        or exists (select 1 from series p where p.id = post.series_id));
alter table publication_item enable row level security;
alter table publication_item force row level security;
create policy tenant_isolation on publication_item
    using ((select ahem_across_owners())
        or exists (select 1 from publication p where p.id = publication_item.publication_id));
alter table publication_step enable row level security;
alter table publication_step force row level security;
create policy tenant_isolation on publication_step
    using ((select ahem_across_owners())
        or exists (select 1 from publication p where p.id = publication_step.publication_id));
alter table publication_item_media enable row level security;
alter table publication_item_media force row level security;
create policy tenant_isolation on publication_item_media
    using ((select ahem_across_owners())
        or exists (select 1 from publication_item p where p.id = publication_item_media.item_id));
alter table media_variant enable row level security;
alter table media_variant force row level security;
create policy tenant_isolation on media_variant
    using ((select ahem_across_owners())
        or exists (select 1 from media_asset p where p.id = media_variant.asset_id));
alter table kit_import_link enable row level security;
alter table kit_import_link force row level security;
create policy tenant_isolation on kit_import_link
    using ((select ahem_across_owners())
        or exists (select 1 from series p where p.id = kit_import_link.series_id));
alter table youtube_quota_usage enable row level security;
alter table youtube_quota_usage force row level security;
create policy tenant_isolation on youtube_quota_usage
    using ((select ahem_across_owners())
        or exists (select 1 from social_account p where p.id = youtube_quota_usage.account_id));
alter table x_read_cost enable row level security;
alter table x_read_cost force row level security;
create policy tenant_isolation on x_read_cost
    using ((select ahem_across_owners())
        or exists (select 1 from social_account p where p.id = x_read_cost.account_id));
alter table post_composition enable row level security;
alter table post_composition force row level security;
create policy tenant_isolation on post_composition
    using ((select ahem_across_owners())
        or exists (select 1 from post p where p.id = post_composition.post_id));
alter table post_composition_media enable row level security;
alter table post_composition_media force row level security;
create policy tenant_isolation on post_composition_media
    using ((select ahem_across_owners())
        or exists (select 1 from post_composition p where p.post_id = post_composition_media.post_id));
alter table post_composition_target enable row level security;
alter table post_composition_target force row level security;
create policy tenant_isolation on post_composition_target
    using ((select ahem_across_owners())
        or exists (select 1 from post_composition p where p.post_id = post_composition_target.post_id));
alter table post_composition_target_media enable row level security;
alter table post_composition_target_media force row level security;
create policy tenant_isolation on post_composition_target_media
    using ((select ahem_across_owners())
        or exists (select 1 from post_composition_target p where p.id = post_composition_target_media.target_id));
alter table post_composition_target_item enable row level security;
alter table post_composition_target_item force row level security;
create policy tenant_isolation on post_composition_target_item
    using ((select ahem_across_owners())
        or exists (select 1 from post_composition_target p where p.id = post_composition_target_item.target_id));
alter table post_composition_target_item_media enable row level security;
alter table post_composition_target_item_media force row level security;
create policy tenant_isolation on post_composition_target_item_media
    using ((select ahem_across_owners())
        or exists (select 1 from post_composition_target_item p where p.id = post_composition_target_item_media.item_id));

/* Identity and administration: the user, an instance administrator, and work that crosses users. */
alter table app_user enable row level security;
alter table app_user force row level security;
create policy tenant_isolation on app_user
    using (id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table api_key enable row level security;
alter table api_key force row level security;
create policy tenant_isolation on api_key
    using (owner_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table oauth_grant enable row level security;
alter table oauth_grant force row level security;
create policy tenant_isolation on oauth_grant
    using (owner_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table oauth_authorization_code enable row level security;
alter table oauth_authorization_code force row level security;
create policy tenant_isolation on oauth_authorization_code
    using (owner_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table web_session enable row level security;
alter table web_session force row level security;
create policy tenant_isolation on web_session
    using (user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table recovery_code enable row level security;
alter table recovery_code force row level security;
create policy tenant_isolation on recovery_code
    using (user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table user_limit enable row level security;
alter table user_limit force row level security;
create policy tenant_isolation on user_limit
    using (owner_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
alter table oauth_token enable row level security;
alter table oauth_token force row level security;
create policy tenant_isolation on oauth_token
    using ((select ahem_instance_admin()) or (select ahem_across_owners())
        or exists (select 1 from oauth_grant p where p.id = oauth_token.grant_id));
alter table user_invitation enable row level security;
alter table user_invitation force row level security;
create policy tenant_isolation on user_invitation
    using (created_by = (select ahem_current_user_id()) or accepted_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));

/*
 * The audit log: anyone may append, also before signing in; a user reads their own events, an instance
 * administrator reads all of them.
 */
alter table audit_event enable row level security;
alter table audit_event force row level security;
create policy audit_append on audit_event for insert
    with check (true);
create policy audit_read on audit_event for select
    using (actor_user_id = (select ahem_current_user_id())
        or (select ahem_instance_admin()) or (select ahem_across_owners()));
create policy audit_update on audit_event for update
    using ((select ahem_across_owners()));
create policy audit_delete on audit_event for delete
    using ((select ahem_across_owners()));

/* The purge runs as the owner, which the forced policies hold too: it declares that it crosses users. */
create or replace function purge_audit_events(cutoff timestamptz, batch_limit integer) returns integer
    language plpgsql
    security definer
    set search_path = pg_catalog, pg_temp
as $$
declare
    removed integer;
    before text;
begin
    if cutoff is null or cutoff > now() - interval '29 days' then
        raise exception 'audit events younger than 29 days cannot be purged' using errcode = 'check_violation';
    end if;
    if batch_limit is null or batch_limit < 1 or batch_limit > 5000 then
        raise exception 'the batch limit must be between 1 and 5000' using errcode = 'check_violation';
    end if;
    before := coalesce(current_setting('ahem.across_owners', true), '');
    perform set_config('ahem.across_owners', 'on', true);
    delete from "${flyway:defaultSchema}".audit_event where id = any(array(
        select e.id from "${flyway:defaultSchema}".audit_event e where e.at < cutoff order by e.at, e.id limit batch_limit));
    get diagnostics removed = row_count;
    perform set_config('ahem.across_owners', before, true);
    return removed;
end;
$$;
