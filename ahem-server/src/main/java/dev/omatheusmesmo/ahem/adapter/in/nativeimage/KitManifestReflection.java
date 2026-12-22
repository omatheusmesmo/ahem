package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.kit.KitManifest;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        KitManifest.class,
        KitManifest.KitManifestSeries.class,
        KitManifest.KitManifestPost.class,
        KitManifest.KitManifestPublication.class,
        KitManifest.KitManifestComposition.class,
        KitManifest.KitManifestTarget.class
})
final class KitManifestReflection {
    private KitManifestReflection() {
    }
}
