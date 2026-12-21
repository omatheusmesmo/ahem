package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record KitDescriptorRequest(
        @NotNull @Valid KitSeriesRequest series,
        @Size(max = 500) List<@Valid KitPostRequest> posts,
        @Size(max = 50) List<@Valid KitAccountRequest> accounts) {

    public KitDescriptorRequest {
        posts = posts == null ? List.of() : List.copyOf(posts);
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }
}
