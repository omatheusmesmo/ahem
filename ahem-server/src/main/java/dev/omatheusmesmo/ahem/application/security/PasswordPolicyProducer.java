package dev.omatheusmesmo.ahem.application.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;

import dev.omatheusmesmo.ahem.password.PasswordPolicy;
import io.quarkus.runtime.StartupEvent;

@ApplicationScoped
public class PasswordPolicyProducer {

    static final String MIN_LENGTH_KEY = "ahem.security.password.min-length";

    private final PasswordPolicyConfig config;

    public PasswordPolicyProducer(PasswordPolicyConfig config) {
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        policy();
    }

    @Produces
    public PasswordPolicy policy() {
        return fromMinLength(config.minLength());
    }

    static PasswordPolicy fromMinLength(int minLength) {
        try {
            return new PasswordPolicy(minLength);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(MIN_LENGTH_KEY + " is outside the allowed range: a password must have"
                    + " at least " + PasswordPolicy.ABSOLUTE_MIN_LENGTH + " and at most "
                    + PasswordPolicy.MAX_LENGTH + " characters. Remove the setting to use the default of "
                    + PasswordPolicy.ABSOLUTE_MIN_LENGTH + ".", invalid);
        }
    }
}
