package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record KitDescriptorRequest(
        @NotNull @Valid KitSeriesRequest series,
        List<@Valid KitPostRequest> posts,
        List<@Valid KitAccountRequest> accounts) {

    public KitDescriptorRequest {
        posts = posts == null ? List.of() : List.copyOf(posts);
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }
}
