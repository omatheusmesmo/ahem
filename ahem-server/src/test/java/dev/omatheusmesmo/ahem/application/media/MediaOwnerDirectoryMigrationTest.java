package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.adapter.out.media.FilesystemMediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaRelocationRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;

class MediaOwnerDirectoryMigrationTest {

    private static final byte[] BYTES = "made-up media bytes".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path root;

    private final Rows rows = new Rows();
    private MediaOwnerDirectoryMigration migration;
    private String hash;
    private String legacy;

    @BeforeEach
    void storeInTheOldLayout() throws IOException {
        MediaAssetRepository assets = mock(MediaAssetRepository.class);
        when(assets.existsByStoragePathAcrossOwners(anyString()))
                .thenAnswer(call -> rows.points(call.getArgument(0)));
        MediaVariantRepository variants = mock(MediaVariantRepository.class);
        when(variants.existsByStoragePathAcrossOwners(any())).thenReturn(false);
        migration = new MediaOwnerDirectoryMigration(rows, assets, variants, new FilesystemMediaStore(root));
        hash = sha256(BYTES);
        legacy = hash.substring(0, 2) + "/" + hash.substring(2, 4) + "/" + hash;
        write(legacy, BYTES);
    }

    @Test
    void twoOwnersSharingAFileEachGetACopyBeforeItIsRemoved() throws IOException {
        UUID first = rows.add(hash, legacy);
        UUID second = rows.add(hash, legacy);
        write(legacy + ".jpeg", new byte[] { 1, 2, 3 });

        migration.run();

        for (UUID owner : List.of(first, second)) {
            String path = MediaStore.ownerPath(owner, hash);
            assertEquals(path, rows.pathOf(owner));
            assertEquals(hash, sha256(Files.readAllBytes(root.resolve(path))));
            assertTrue(Files.isRegularFile(root.resolve(path + ".jpeg")));
        }
        assertFalse(Files.exists(root.resolve(legacy)));
        assertFalse(Files.exists(root.resolve(legacy + ".jpeg")));
        assertTrue(migration.isFinished());
    }

    @Test
    void aStopAfterTheCopyButBeforeTheRowIsResumed() throws IOException {
        UUID owner = rows.add(hash, legacy);
        write(MediaStore.ownerPath(owner, hash), BYTES);

        migration.run();

        assertEquals(MediaStore.ownerPath(owner, hash), rows.pathOf(owner));
        assertFalse(Files.exists(root.resolve(legacy)));
    }

    @Test
    void aStopAfterTheRowButBeforeTheDeleteLeavesNothingBehind() throws IOException {
        UUID owner = rows.add(hash, "replaced below");
        String target = MediaStore.ownerPath(owner, hash);
        rows.relocate(owner, target);
        write(target, BYTES);

        migration.run();

        assertFalse(Files.exists(root.resolve(legacy)));
        assertTrue(Files.isRegularFile(root.resolve(target)));
    }

    @Test
    void aDamagedFileStaysWithItsRow() throws IOException {
        UUID owner = rows.add(hash, legacy);
        write(legacy, "other bytes".getBytes(StandardCharsets.UTF_8));

        migration.run();

        assertEquals(legacy, rows.pathOf(owner));
        assertTrue(Files.isRegularFile(root.resolve(legacy)));
        assertFalse(Files.exists(root.resolve(MediaStore.ownerPath(owner, hash))));
    }

    @Test
    void aFileOfNoRowIsNeverDeleted() {
        migration.run();

        assertTrue(Files.isRegularFile(root.resolve(legacy)));
    }

    private void write(String storagePath, byte[] content) throws IOException {
        Path file = root.resolve(storagePath);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static final class Rows implements MediaRelocationRepository {

        private final List<StoredFile> files = new ArrayList<>();

        UUID add(String sha256, String storagePath) {
            UUID owner = UUID.randomUUID();
            files.add(new StoredFile(UUID.randomUUID(), null, owner, sha256, storagePath));
            return owner;
        }

        boolean points(String storagePath) {
            return files.stream().anyMatch(file -> file.storagePath().equals(storagePath));
        }

        String pathOf(UUID owner) {
            return files.stream().filter(file -> file.ownerId().equals(owner)).findFirst().orElseThrow()
                    .storagePath();
        }

        void relocate(UUID owner, String storagePath) {
            files.replaceAll(file -> file.ownerId().equals(owner)
                    ? new StoredFile(file.assetId(), null, owner, file.sha256(), storagePath)
                    : file);
        }

        @Override
        public List<StoredFile> findAssetsOutsideOwnerDirectoryAcrossOwners(UUID afterId, int limit) {
            return files.stream()
                    .filter(file -> !file.storagePath().startsWith(file.ownerId() + "/"))
                    .filter(file -> afterId.getMostSignificantBits() == 0)
                    .toList();
        }

        @Override
        public List<StoredFile> findVariantsOutsideOwnerDirectoryAcrossOwners(UUID afterAssetId, String afterVariant,
                int limit) {
            return List.of();
        }

        @Override
        public List<StoredFile> findBySha256AcrossOwners(String sha256) {
            return files.stream().filter(file -> file.sha256().equals(sha256)).toList();
        }

        @Override
        public boolean relocateAcrossOwners(StoredFile file, String storagePath) {
            relocate(file.ownerId(), storagePath);
            return true;
        }
    }
}
