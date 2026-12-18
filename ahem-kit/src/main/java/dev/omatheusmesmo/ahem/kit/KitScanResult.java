package dev.omatheusmesmo.ahem.kit;

import java.util.List;

public record KitScanResult(KitDescriptor descriptor, List<KitProblem> problems) {

    public KitScanResult {
        problems = problems == null ? List.of() : List.copyOf(problems);
    }
}
