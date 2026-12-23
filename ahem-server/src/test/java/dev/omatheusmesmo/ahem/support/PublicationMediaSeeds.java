package dev.omatheusmesmo.ahem.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

public final class PublicationMediaSeeds {

    private PublicationMediaSeeds() {
    }

    public static void insert(Connection db, UUID accountId, UUID publicationId, UUID itemId, UUID mediaAssetId,
            String status) throws SQLException {
        Timestamp now = Timestamp.from(Instant.now());
        try (PreparedStatement account = db.prepareStatement(
                "insert into social_account (owner_user_id, id, network, external_id, handle, status, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, 'X', ?, ?, 'ACTIVE', ?, ?)")) {
            account.setObject(1, accountId);
            account.setString(2, "ext-" + accountId);
            account.setString(3, "@media-" + accountId);
            account.setTimestamp(4, now);
            account.setTimestamp(5, now);
            account.executeUpdate();
        }
        try (PreparedStatement publication = db.prepareStatement(
                "insert into publication (owner_user_id, id, account_id, network, format, status, version, created_at, updated_at)"
                        + " values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, 'X', 'X_THREAD', ?, 0, ?, ?)")) {
            publication.setObject(1, publicationId);
            publication.setObject(2, accountId);
            publication.setString(3, status);
            publication.setTimestamp(4, now);
            publication.setTimestamp(5, now);
            publication.executeUpdate();
        }
        try (PreparedStatement item = db.prepareStatement(
                "insert into publication_item (id, publication_id, position, text) values (?, ?, 0, 'hello')")) {
            item.setObject(1, itemId);
            item.setObject(2, publicationId);
            item.executeUpdate();
        }
        if (mediaAssetId != null) {
            try (PreparedStatement link = db.prepareStatement(
                    "insert into publication_item_media (item_id, media_asset_id, position, role)"
                            + " values (?, ?, 0, 'PRIMARY')")) {
                link.setObject(1, itemId);
                link.setObject(2, mediaAssetId);
                link.executeUpdate();
            }
        }
    }

    public static void updateStatus(Connection db, UUID publicationId, String status) throws SQLException {
        try (PreparedStatement update = db.prepareStatement("update publication set status = ? where id = ?")) {
            update.setString(1, status);
            update.setObject(2, publicationId);
            update.executeUpdate();
        }
    }

    public static void delete(Connection db, UUID accountId, UUID publicationId) throws SQLException {
        try (PreparedStatement publication = db.prepareStatement("delete from publication where id = ?")) {
            publication.setObject(1, publicationId);
            publication.executeUpdate();
        }
        try (PreparedStatement account = db.prepareStatement("delete from social_account where id = ?")) {
            account.setObject(1, accountId);
            account.executeUpdate();
        }
    }
}
