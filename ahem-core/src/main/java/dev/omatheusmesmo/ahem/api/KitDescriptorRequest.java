package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record KitDescriptorRequest(
        @NotNull(message = "is required") @Valid KitSeriesRequest series,
        @Size(max = 500, message = "must have at most {max} entries") List<@Valid KitPostRequest> posts,
        @Size(max = 50, message = "must have at most {max} entries") List<@Valid KitAccountRequest> accounts) {

    public KitDescriptorRequest {
        posts = posts == null ? List.of() : List.copyOf(posts);
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }
}
