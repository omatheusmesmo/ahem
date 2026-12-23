package dev.omatheusmesmo.ahem.application.media;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Puts stored media back into the layout without owner directories and runs the startup task against the database.
 */
@QuarkusTest
class MediaOwnerDirectoryMigrationDatabaseTest {

    @Inject
    OwnerScope ownerScope;

    @Inject
    MediaOwnerDirectoryMigration migration;

    @Inject
    MediaService media;

    @Inject
    MediaVariantService variants;

    @Test
    void assetsAndVariantsOfTheOldLayoutMoveToTheirOwner() throws SQLException, IOException {
        int width = ThreadLocalRandom.current().nextInt(1080, 1300);
        UUID jpeg = upload(MediaFixtures.jpeg(width, 1080), "a.jpg");
        UUID png = upload(MediaFixtures.transparentPng(width, 1081), "a.png");
        ownerScope.actingAs(Owners.admin(), () -> variants.prepareInstagramJpeg(Owners.admin(), jpeg).orElseThrow());
        ownerScope.actingAs(Owners.admin(), () -> variants.prepareInstagramJpeg(Owners.admin(), png).orElseThrow());
        List<String> ownerPaths = paths(jpeg, png);
        assertEquals(4, ownerPaths.size());
        Path root = SecurityTestResource.mediaRoot();
        String prefix = Owners.admin() + "/";
        for (String path : ownerPaths.stream().distinct().toList()) {
            Path legacy = root.resolve(path.substring(prefix.length()));
            Files.createDirectories(legacy.getParent());
            Files.move(root.resolve(path), legacy);
        }
        makeLegacy("update media_asset set storage_path = substr(storage_path, 38) where id in (?, ?)", jpeg, png);
        makeLegacy("update media_variant set storage_path = substr(storage_path, 38) where asset_id in (?, ?)", jpeg,
                png);

        migration.run();

        assertEquals(ownerPaths, paths(jpeg, png));
        for (String path : ownerPaths) {
            assertTrue(Files.isRegularFile(root.resolve(path)));
            assertFalse(Files.exists(root.resolve(path.substring(prefix.length()))));
        }
        assertTrue(ownerScope.actingAs(Owners.admin(), () -> media.resolveContent(Owners.admin(), jpeg)).isPresent());
    }

    private UUID upload(byte[] bytes, String name) {
        return ownerScope.actingAs(Owners.admin(),
                () -> media.upload(Owners.admin(), new ByteArrayInputStream(bytes), name)).asset().id();
    }

    private static List<String> paths(UUID first, UUID second) throws SQLException {
        String sql = "select storage_path from media_asset where id in (?, ?) union all"
                + " select storage_path from media_variant where asset_id in (?, ?) order by 1";
        try (Connection db = database(); PreparedStatement select = db.prepareStatement(sql)) {
            select.setObject(1, first);
            select.setObject(2, second);
            select.setObject(3, first);
            select.setObject(4, second);
            List<String> found = new ArrayList<>();
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    found.add(rows.getString(1));
                }
            }
            return found;
        }
    }

    private static void makeLegacy(String sql, UUID first, UUID second) throws SQLException {
        try (Connection db = database(); PreparedStatement update = db.prepareStatement(sql)) {
            update.setObject(1, first);
            update.setObject(2, second);
            update.executeUpdate();
        }
    }

    private static Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }
}
