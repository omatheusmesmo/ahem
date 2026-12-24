package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The developer app of the caller for one network. The secret is stored encrypted and never returned.
 * <p>
 * Each value is one run of visible ASCII characters (RFC 6749, appendix A), which refuses a paste that took more than
 * the value with it. Blank space around it is dropped.
 *
 * @param configurationId a login configuration of the app, which only Instagram has, or null
 */
public record NetworkAppRequest(
        @NotBlank @Size(max = 512) @Pattern(regexp = NetworkAppRequest.ONE_VALUE) String clientId,
        @NotBlank @Size(max = 2048) @Pattern(regexp = NetworkAppRequest.ONE_VALUE) String clientSecret,
        @Size(max = 512, message = "must have at most {max} characters") @Pattern(regexp = NetworkAppRequest.ONE_VALUE, message = "must be one value without spaces or special characters") String configurationId) {

    public static final String ONE_VALUE = "\\s*+[!-~]++\\s*+";

    public NetworkAppRequest(String clientId, String clientSecret) {
        this(clientId, clientSecret, null);
    }

    @Override
    public String toString() {
        return "NetworkAppRequest[clientId=" + clientId + "]";
    }
}
