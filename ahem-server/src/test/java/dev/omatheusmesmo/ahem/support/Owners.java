package dev.omatheusmesmo.ahem.support;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The owner that seeded test data belongs to: the bootstrap administrator, whose API key the tests use.
 */
public final class Owners {

    private static volatile UUID cachedAdmin;

    private Owners() {
    }

    public static UUID admin() {
        UUID known = cachedAdmin;
        if (known == null) {
            known = findAdmin();
            cachedAdmin = known;
        }
        return known;
    }

    /**
     * Looks the administrator up again. A test class that may run against another database than the one the cached
     * id came from uses this one: the packaged application of the integration tests is started more than once.
     */
    public static UUID freshAdmin() {
        UUID found = findAdmin();
        cachedAdmin = found;
        return found;
    }

    private static UUID findAdmin() {
        List<Map<String, Object>> admins = new ArrayList<>();
        for (int page = 0;; page++) {
            List<Map<String, Object>> users = ApiKeys.asAdmin()
                    .queryParam("page", page).queryParam("size", 100)
                    .when().get("/api/v1/admin/users")
                    .then().statusCode(200)
                    .extract().jsonPath().getList("$");
            if (users.isEmpty()) {
                break;
            }
            users.stream().filter(user -> "INSTANCE_ADMIN".equals(user.get("instanceRole"))).forEach(admins::add);
        }
        return admins.stream()
                .min(Comparator.comparing(user -> Instant.parse((String) user.get("createdAt"))))
                .map(user -> UUID.fromString((String) user.get("id")))
                .orElseThrow(() -> new AssertionError("There is no instance administrator"));
    }
}
