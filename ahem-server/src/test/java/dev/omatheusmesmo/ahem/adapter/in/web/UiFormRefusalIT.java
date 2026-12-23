package dev.omatheusmesmo.ahem.adapter.in.web;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class UiFormRefusalIT extends UiFormRefusalAssertions {

    private static final String ADMIN = "(select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1)";

    DevServicesContext devServices;

    private final List<Row> seeded = new ArrayList<>();

    private record Row(String table, UUID id) {
    }

    @AfterEach
    void deleteSeededRows() {
        seeded.reversed()
                .forEach(row -> execute("delete from " + row.table() + " where id = ?", row.id()));
        seeded.clear();
    }

    @Override
    protected Seeded seed(PublicationStatus status) {
        String slug = "it-form-" + UUID.randomUUID().toString().substring(0, 8);
        UUID account = UUID.randomUUID();
        UUID series = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        UUID publication = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant scheduledAt = now.plus(3, ChronoUnit.DAYS);
        Timestamp published = status == PublicationStatus.PUBLISHED ? Timestamp.from(now) : null;
        login();
        execute("insert into social_account (owner_user_id, id, network, external_id, handle, display_name, status,"
                + " created_at, updated_at) values (" + ADMIN + ", ?, 'X', ?, '@form', 'Form', 'ACTIVE', ?, ?)",
                account, "ext-" + slug, Timestamp.from(now), Timestamp.from(now));
        seeded.add(new Row("social_account", account));
        execute("insert into series (owner_user_id, id, slug, title, timezone) values (" + ADMIN
                + ", ?, ?, 'Form series', ?)", series, slug, Series.DEFAULT_TIMEZONE);
        seeded.add(new Row("series", series));
        execute("insert into post (id, series_id, ordinal, slug, title) values (?, ?, 1, 'p1', 'Form headline')", post,
                series);
        seeded.add(new Row("post", post));
        execute("insert into publication (owner_user_id, id, post_id, account_id, network, format, status, scheduled_at, published_at, ai_generated, version, created_at, updated_at) values ("
                + ADMIN + ", ?, ?, ?, 'X', 'X_THREAD', ?, ?, ?, false, 1, ?, ?)", publication, post, account,
                status.name(), Timestamp.from(scheduledAt), published, Timestamp.from(now), Timestamp.from(now));
        seeded.add(new Row("publication", publication));
        execute("insert into publication_item (id, publication_id, position, text) values (?, ?, 0, 'Body')",
                UUID.randomUUID(), publication);
        return new Seeded(publication, 1, scheduledAt, slug);
    }

    @Override
    protected UUID openTask(UUID publicationId) {
        UUID task = UUID.randomUUID();
        execute("insert into manual_task (owner_user_id, id, publication_id, kind, title, instructions, link, status, created_at) values ("
                + ADMIN
                + ", ?, ?, 'LINKEDIN_METRICS', 'Enter numbers', 'Open analytics', 'https://linkedin.test/posts/form', 'OPEN', ?)",
                task, publicationId, Timestamp.from(Instant.now()));
        seeded.add(new Row("manual_task", task));
        return task;
    }

    private void execute(String sql, Object... values) {
        Map<String, String> properties = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        try (Connection database = new Driver().connect(properties.get("quarkus.datasource.jdbc.url"), credentials);
                PreparedStatement statement = database.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
