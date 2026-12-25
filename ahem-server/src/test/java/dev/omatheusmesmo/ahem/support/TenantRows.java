package dev.omatheusmesmo.ahem.support;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;

/**
 * One user with a row in every table that holds user owned rows, written as the superuser that owns the test
 * database, which row level security does not apply to. Every row carries at least one of the ids in
 * {@link #ids()}, so that a reader can tell whose it is. Nothing here is due, so that the jobs of other tests
 * leave it alone, and {@link #delete()} removes it again.
 */
public record TenantRows(UUID user, UUID account, UUID series, UUID post, UUID publication, UUID item, UUID asset,
        UUID client, UUID grant, UUID app) {

    public static TenantRows insert() throws SQLException {
        TenantRows rows = new TenantRows(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID());
        rows.write();
        return rows;
    }

    public List<UUID> ids() {
        return List.of(user, account, series, post, publication, item, asset, grant, app);
    }

    private void write() throws SQLException {
        String suffix = user.toString();
        execute("""
                insert into app_user (id, username, password_hash, instance_role, role_ceiling, status, created_at,
                    updated_at) values ('%1$s', 'rls-%1$s', '!', 'USER', 'APPROVER', 'ACTIVE', now(), now())
                """.formatted(user),
                """
                        insert into user_network_app (id, owner_user_id, network, client_id, provider,
                            secret_ciphertext, secret_nonce, key_version, created_at, updated_at)
                        values ('%s', '%s', 'X', 'made-up', 'config', '\\x00', '\\x00', 1, now(), now())
                        """.formatted(app, user),
                """
                        insert into social_account (id, owner_user_id, network, external_id, handle, status,
                            created_at, updated_at)
                        values ('%s', '%s', 'X', '%s', 'handle', 'DISABLED', now(), now())
                        """.formatted(account, user, suffix),
                """
                        insert into credential (id, account_id, owner_user_id, kind, ciphertext, nonce, key_version,
                            created_at, updated_at)
                        values (gen_random_uuid(), '%s', '%s', 'ACCESS_TOKEN', '\\x00', '\\x00', 1, now(), now())
                        """.formatted(account, user),
                """
                        insert into oauth_pending (state, owner_user_id, network, pkce_verifier, redirect_uri,
                            created_at, expires_at)
                        values ('%1$s', '%1$s', 'X', 'made-up', 'http://localhost', now(), now() + interval '1 hour')
                        """.formatted(user),
                "insert into user_settings (owner_user_id, updated_at) values ('%s', now())".formatted(user),
                "insert into user_limit (owner_user_id, updated_at) values ('%s', now())".formatted(user),
                "insert into dispatch_turn (owner_user_id, served) values ('%s', 0)".formatted(user),
                "insert into series (id, owner_user_id, slug, title) values ('%s', '%s', 'rls', 'RLS')"
                        .formatted(series, user),
                "insert into post (id, series_id, ordinal, slug, title) values ('%s', '%s', 1, 'one', 'One')"
                        .formatted(post, series),
                """
                        insert into publication (id, owner_user_id, post_id, account_id, network, format, status,
                            version, created_at, updated_at)
                        values ('%s', '%s', '%s', '%s', 'X', 'X_THREAD', 'DRAFT', 0, now(), now())
                        """.formatted(publication, user, post, account),
                "insert into publication_item (id, publication_id, position, text) values ('%s', '%s', 0, 'text')"
                        .formatted(item, publication),
                """
                        insert into publication_step (id, publication_id, position, action, status, updated_at)
                        values (gen_random_uuid(), '%s', 0, 'create-post', 'DONE', now())
                        """.formatted(publication),
                """
                        insert into media_asset (id, owner_user_id, sha256, original_filename, content_type,
                            size_bytes, storage_path, created_at, last_uploaded_at)
                        values ('%s', '%s', '%s', 'made-up.png', 'image/png', 1, '%2$s/made-up', now(), now())
                        """.formatted(asset, user, "0".repeat(64)),
                "insert into media_file_deletion (storage_path, owner_user_id) values ('%1$s/gone', '%1$s')"
                        .formatted(user),
                """
                        insert into media_variant (asset_id, variant_name, sha256, size_bytes, storage_path)
                        values ('%s', 'jpeg', '%s', 1, '%s/made-up.jpg')
                        """.formatted(asset, "0".repeat(64), user),
                """
                        insert into publication_item_media (item_id, media_asset_id, position, role)
                        values ('%s', '%s', 0, 'IMAGE')
                        """.formatted(item, asset),
                """
                        insert into post_composition (post_id, body, ai_generated, revision, created_at, updated_at)
                        values ('%s', 'text', false, 0, now(), now())
                        """.formatted(post),
                """
                        insert into post_composition_media (post_id, position, media_asset_id) values ('%s', 0, '%s')
                        """.formatted(post, asset),
                """
                        insert into post_composition_target (id, post_id, account_id, position, single_post,
                            media_overridden) values ('%s', '%s', '%s', 0, false, false)
                        """.formatted(item, post, account),
                """
                        insert into post_composition_target_media (target_id, position, media_asset_id)
                        values ('%s', 0, '%s')
                        """.formatted(item, asset),
                """
                        insert into post_composition_target_item (id, target_id, position, text)
                        values ('%s', '%s', 0, 'text')
                        """.formatted(item, item),
                """
                        insert into post_composition_target_item_media (item_id, position, media_asset_id, role)
                        values ('%s', 0, '%s', 'IMAGE')
                        """.formatted(item, asset),
                """
                        insert into manual_task (id, owner_user_id, publication_id, kind, title, instructions, status,
                            created_at)
                        values (gen_random_uuid(), '%s', '%s', 'MADE_UP', 'Title', 'Text', 'DONE', now())
                        """.formatted(user, publication),
                """
                        insert into metric_snapshot (id, owner_user_id, publication_id, captured_at, source)
                        values (gen_random_uuid(), '%s', '%s', now(), 'MANUAL')
                        """.formatted(user, publication),
                """
                        insert into kit_import_link (id, series_id, post_kit_folder, publication_kit_folder, post_id,
                            publication_id)
                        values (gen_random_uuid(), '%s', 'post', 'publication', '%s', '%s')
                        """.formatted(series, post, publication),
                """
                        insert into youtube_quota_usage (id, account_id, quota_date, bucket, units_used, updated_at)
                        values (gen_random_uuid(), '%s', date '2020-01-01', 'GENERAL', 1, now())
                        """.formatted(account),
                """
                        insert into x_read_cost (id, account_id, publication_id, tweet_count, cost_usd, recorded_at)
                        values (gen_random_uuid(), '%s', '%s', 1, 0.001, now() - interval '3650 days')
                        """.formatted(account, publication),
                """
                        insert into api_key (id, owner_user_id, name, key_hash, prefix, roles, created_at, revoked_at)
                        values (gen_random_uuid(), '%s', 'rls', replace('%1$s', '-', ''), 'made-up', 'reader',
                            now(), now())
                        """.formatted(user),
                """
                        insert into oauth_client (id, client_name, redirect_uris, token_endpoint_auth_method,
                            created_at) values ('%s', 'rls', 'http://localhost', 'none', now())
                        """.formatted(client),
                """
                        insert into oauth_grant (id, owner_user_id, client_id, client_name, role, created_at,
                            last_used_at)
                        values ('%s', '%s', '%s', 'rls', 'reader', now(), now())
                        """.formatted(grant, user, client),
                """
                        insert into oauth_authorization_code (id, owner_user_id, code_hash, client_id, redirect_uri,
                            code_challenge, code_challenge_method, role, created_at, expires_at)
                        values (gen_random_uuid(), '%s', replace('%1$s', '-', ''), '%2$s', 'http://localhost',
                            'made-up', 'S256', 'reader', now(), now() + interval '1 hour')
                        """.formatted(user, client),
                """
                        insert into oauth_device_authorization (id, device_code_hash, user_code_hash, client_id,
                            status, owner_user_id, role, created_at, expires_at, interval_seconds)
                        values (gen_random_uuid(), replace('%1$s', '-', ''), replace('%1$s', '-', ''), '%2$s',
                            'APPROVED', '%1$s', 'reader', now(), now() + interval '1 hour', 10)
                        """.formatted(user, client),
                """
                        insert into oauth_token (id, grant_id, token_hash, kind, generation, created_at, expires_at)
                        values (gen_random_uuid(), '%s', replace('%1$s', '-', ''), 'ACCESS', 1, now(),
                            now() + interval '1 hour')
                        """.formatted(grant),
                """
                        insert into web_session (id, token_hash, user_id, session_version, created_at, last_seen_at,
                            expires_at, sign_in_address, last_seen_address)
                        values (gen_random_uuid(), replace('%1$s', '-', ''), '%1$s', 1, now(), now(),
                            now() + interval '1 hour', 'made-up', 'made-up')
                        """.formatted(user),
                """
                        insert into recovery_code (id, user_id, code_hash, created_at)
                        values (gen_random_uuid(), '%s', '!', now())
                        """.formatted(user),
                """
                        insert into passkey_credential (id, user_id, credential_id, aaguid, public_key, algorithm,
                            signature_counter, label, relying_party_id, transports, created_at)
                        values (gen_random_uuid(), '%s', '%1$s', gen_random_uuid(), 'made-up', -7, 0, 'rls',
                            'localhost', '', now())
                        """.formatted(user),
                """
                        insert into passkey_ceremony (id, user_id, ceremony_type, challenge_hash, expires_at)
                        values (gen_random_uuid(), '%s', 'ASSERTION', replace('%1$s', '-', ''),
                            now() + interval '1 hour')
                        """.formatted(user),
                """
                        insert into user_invitation (id, email, role_ceiling, token_hash, created_by, created_at,
                            expires_at)
                        values (gen_random_uuid(), '%1$s@example.invalid', 'READER', replace('%1$s', '-', ''),
                            '%1$s', now(), now() + interval '1 hour')
                        """.formatted(user),
                """
                        insert into audit_event (id, at, actor, actor_type, action, outcome, actor_user_id)
                        values (gen_random_uuid(), now(), 'rls', 'test', 'TEST_SEED', 'SUCCESS', '%s')
                        """.formatted(user));
    }

    public void delete() throws SQLException {
        execute("delete from audit_event where actor_user_id = '" + user + "'",
                "delete from user_invitation where created_by = '" + user + "'",
                "delete from x_read_cost where account_id = '" + account + "'",
                "delete from kit_import_link where series_id = '" + series + "'",
                "delete from publication where owner_user_id = '" + user + "'",
                "delete from post where series_id = '" + series + "'",
                "delete from series where owner_user_id = '" + user + "'",
                "delete from media_asset where owner_user_id = '" + user + "'",
                "delete from media_file_deletion where owner_user_id = '" + user + "'",
                "delete from oauth_pending where owner_user_id = '" + user + "'",
                "delete from social_account where owner_user_id = '" + user + "'",
                "delete from oauth_authorization_code where owner_user_id = '" + user + "'",
                "delete from oauth_device_authorization where owner_user_id = '" + user + "'",
                "delete from oauth_grant where owner_user_id = '" + user + "'",
                "delete from oauth_client where id = '" + client + "'",
                "delete from api_key where owner_user_id = '" + user + "'",
                "delete from app_user where id = '" + user + "'");
    }

    public static Connection asOwner() throws SQLException {
        return DriverManager.getConnection(
                ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class), OWNER_DB_USER,
                OWNER_DB_PASSWORD);
    }

    public static void execute(String... statements) throws SQLException {
        try (Connection database = asOwner(); Statement statement = database.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    public static List<String> query(String sql) throws SQLException {
        try (Connection database = asOwner();
                Statement statement = database.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }
}
