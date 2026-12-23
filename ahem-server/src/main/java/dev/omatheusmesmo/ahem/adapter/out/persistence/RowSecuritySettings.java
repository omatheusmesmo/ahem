package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.ActingUser;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.application.tenancy.Tenant;

/**
 * The transaction local settings the row level security policies read. Every one is written every time, with an
 * empty value for "none", so that nothing depends on what the connection held before.
 */
@ApplicationScoped
class RowSecuritySettings {

    private static final String WRITE = """
            select set_config('ahem.user_id', ?, true),
                   set_config('ahem.across_owners', ?, true),
                   set_config('ahem.instance_admin', ?, true)
            """;

    private static final String ON = "on";

    private final ActingUser actingUser;

    RowSecuritySettings(ActingUser actingUser) {
        this.actingUser = actingUser;
    }

    /** A named scope wins over the signed in user, who is not even asked then: authentication runs in one. */
    void write(Connection connection) throws SQLException {
        Tenant tenant = OwnerScope.current().orElse(null);
        UUID user = tenant == null ? actingUser.userId().orElse(null) : tenant.owner();
        boolean across = tenant != null && tenant.acrossOwners();
        boolean admin = tenant == null && user != null && actingUser.isInstanceAdmin();
        try (PreparedStatement statement = connection.prepareStatement(WRITE)) {
            statement.setString(1, user == null ? "" : user.toString());
            statement.setString(2, across ? ON : "");
            statement.setString(3, admin ? ON : "");
            statement.execute();
        }
    }
}
