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

    /** The same choice the V9 migration makes, for rows that a test inserts with plain SQL. */
    public static final String ADMIN_ID_SQL = "(select id from app_user where instance_role = 'INSTANCE_ADMIN'"
            + " order by created_at, id limit 1)";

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
