package dev.omatheusmesmo.ahem.kit;

import java.util.List;

public record KitDescriptor(KitSeriesDescriptor series, List<KitPostDescriptor> posts, List<KitAccountBinding> accounts) {

    public KitDescriptor {
        posts = posts == null ? List.of() : List.copyOf(posts);
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }
}
