package dev.omatheusmesmo.ahem.application.media;

import java.nio.file.Path;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
import dev.omatheusmesmo.ahem.application.port.DiskSpace;
import dev.omatheusmesmo.ahem.application.port.MediaUsageRepository;

/**
 * Reports the media volume and records once that it is getting full. It warns below twice the reserve and can warn
 * again only after the free space has been above three times the reserve. The audit log remembers which of the two
 * happened last, so a restart does not repeat the warning.
 */
@ApplicationScoped
public class StorageService {

    public static final String LOW = "STORAGE_LOW";
    public static final String RECOVERED = "STORAGE_RECOVERED";

    private static final long WARN_BELOW_RESERVES = 2;
    private static final long REARM_ABOVE_RESERVES = 3;
    private static final String SYSTEM = "system";
    private static final Logger LOG = Logger.getLogger(StorageService.class);

    private final DiskSpace disk;
    private final MediaUsageRepository usage;
    private final AuditEventRepository events;
    private final AuditService audit;
    private final MediaConfig config;

    public StorageService(DiskSpace disk, MediaUsageRepository usage, AuditEventRepository events,
            AuditService audit, MediaConfig config) {
        this.disk = disk;
        this.usage = usage;
        this.events = events;
        this.audit = audit;
        this.config = config;
    }

    public StorageStatus status() {
        Path root = Path.of(config.root());
        return new StorageStatus(disk.totalBytes(root), disk.usableBytes(root), usage.storedBytesAcrossOwners(),
                config.minFreeSpace().asLongValue());
    }

    public synchronized void checkFreeSpace() {
        long reserve = config.minFreeSpace().asLongValue();
        if (reserve <= 0) {
            return;
        }
        long free = disk.usableBytes(Path.of(config.root()));
        boolean warned = events.latestAction(Set.of(LOW, RECOVERED)).filter(LOW::equals).isPresent();
        if (!warned && free / WARN_BELOW_RESERVES < reserve) {
            LOG.warnf("The media volume has %d bytes free, close to the %d byte reserve below which uploads are"
                    + " refused", free, reserve);
            record(LOW, free, reserve);
        } else if (warned && free / REARM_ABOVE_RESERVES >= reserve) {
            record(RECOVERED, free, reserve);
        }
    }

    private void record(String action, long free, long reserve) {
        audit.recordFor(null, SYSTEM, SYSTEM, action, "free=" + free + " reserve=" + reserve, "SUCCESS", null);
    }
}
