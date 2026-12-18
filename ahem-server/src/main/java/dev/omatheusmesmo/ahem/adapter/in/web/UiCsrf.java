package dev.omatheusmesmo.ahem.adapter.in.web;

import java.security.SecureRandom;
import java.util.Base64;

import jakarta.enterprise.context.ApplicationScoped;

import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.Session;

@ApplicationScoped
public class UiCsrf {

    static final String SESSION_KEY = "ahem.ui.csrf";
    static final String FORM_FIELD = "csrf-token";

    private final SecureRandom random = new SecureRandom();

    public String token(RoutingContext context) {
        Session session = context.session();
        if (session == null) {
            return "";
        }
        Object existing = session.get(SESSION_KEY);
        if (existing instanceof String value && !value.isBlank()) {
            return value;
        }
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        session.put(SESSION_KEY, token);
        return token;
    }

    public boolean valid(RoutingContext context, String submitted) {
        Session session = context.session();
        if (session == null || submitted == null || submitted.isBlank()) {
            return false;
        }
        Object expected = session.get(SESSION_KEY);
        return expected instanceof String value && value.equals(submitted);
    }
}
