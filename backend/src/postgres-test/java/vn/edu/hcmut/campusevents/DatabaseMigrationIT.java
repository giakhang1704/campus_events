package vn.edu.hcmut.campusevents;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.edu.hcmut.campusevents.config.DatabaseMigrationConfig;
import vn.edu.hcmut.campusevents.repository.jdbc.JdbcEnvironmentRepository;
import javax.sql.DataSource;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual PostgreSQL 17 in an isolated temporary directory, without Docker or development data. */
class DatabaseMigrationIT {
    static EmbeddedPostgres postgres;
    DataSource data;
    JdbcTemplate jdbc;
    Flyway flyway;

    @BeforeAll static void start() throws Exception {
        postgres = EmbeddedPostgres.builder().setPort(0)
                .setServerConfig("listen_addresses", "127.0.0.1").start();
    }
    @AfterAll static void stop() throws Exception { if (postgres != null) postgres.close(); }
    @BeforeEach void database() throws Exception {
        String name = "migration_" + java.util.UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(postgres.getPostgresDatabase()).execute("CREATE DATABASE " + name);
        data = postgres.getDatabase("postgres", name);
        jdbc = new JdbcTemplate(data);
        flyway = Flyway.configure().dataSource(data).schemas("campus").defaultSchema("campus")
                .cleanDisabled(true).load();
    }

    private void legacy() throws Exception {
        jdbc.execute(Files.readString(Path.of("../database/schema/01_schema.sql")));
        jdbc.update("INSERT INTO campus.organization_units(name) VALUES ('Keep this unit')");
    }

    @Test void emptyDatabaseMigratesAndRestartIsIdempotent() {
        DatabaseMigrationConfig.migrate(flyway, false);
        assertEquals(15, new JdbcEnvironmentRepository(jdbc).countTables());
        assertEquals(0, flyway.info().pending().length);
        jdbc.update("INSERT INTO campus.organization_units(name) VALUES ('Keep this unit')");
        DatabaseMigrationConfig.migrate(flyway, false);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM campus.organization_units", Integer.class));
        assertThrows(Exception.class, flyway::clean);
    }

    @Test void legacyRequiresExplicitOptInAndKeepsDataAndIdentity() throws Exception {
        legacy();
        assertThrows(IllegalStateException.class, () -> DatabaseMigrationConfig.migrate(flyway, false));
        assertNull(jdbc.queryForObject("SELECT to_regclass('campus.flyway_schema_history')::text", String.class));
        DatabaseMigrationConfig.migrate(flyway, true);
        assertEquals("Keep this unit", jdbc.queryForObject("SELECT name FROM campus.organization_units WHERE id=1", String.class));
        assertEquals(0, flyway.info().pending().length);
        assertEquals(15, new JdbcEnvironmentRepository(jdbc).countTables());
    }

    @Test void partialLegacySchemaIsRejectedWithoutChangingIt() throws Exception {
        legacy();
        jdbc.execute("ALTER TABLE campus.organization_units DROP COLUMN name");
        assertThrows(IllegalStateException.class, () -> DatabaseMigrationConfig.migrate(flyway, true));
        assertNull(jdbc.queryForObject("SELECT to_regclass('campus.flyway_schema_history')::text", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM campus.organization_units", Integer.class));
    }

    @Test void modifiedMigrationChecksumStopsStartup() {
        DatabaseMigrationConfig.migrate(flyway, false);
        jdbc.update("UPDATE campus.flyway_schema_history SET checksum=123 WHERE version='2'");
        assertThrows(Exception.class, () -> DatabaseMigrationConfig.migrate(flyway, false));
    }

    @Test void legacyHigherYearsBecomeFourWithoutDuplicateRestrictions() throws Exception {
        legacy();
        jdbc.execute("""
            INSERT INTO campus.departments(code,name) VALUES('TEST','Test');
            INSERT INTO campus.users(full_name,email,password_hash,role,organization_unit_id)
            VALUES('Organizer','test@example.test','hash','ORGANIZER',1);
            INSERT INTO campus.student_profiles(user_id,student_code,department_id,study_year) VALUES(1,'TEST001',1,7);
            INSERT INTO campus.events(organizer_id,organization_unit_id,title,description,location,registration_opens_at,registration_closes_at,starts_at,ends_at,capacity)
            VALUES(1,1,'Test','Test','Test',now()+interval '1 day',now()+interval '2 days',now()+interval '3 days',now()+interval '4 days',10);
            INSERT INTO campus.event_study_years VALUES(1,4),(1,5),(1,7);
            """);
        DatabaseMigrationConfig.migrate(flyway, true);
        assertEquals(4, jdbc.queryForObject("SELECT study_year FROM campus.student_profiles WHERE user_id=1", Integer.class));
        assertEquals(java.util.List.of(4), jdbc.queryForList("SELECT study_year::integer FROM campus.event_study_years WHERE event_id=1", Integer.class));
        assertThrows(Exception.class, () -> jdbc.update("UPDATE campus.student_profiles SET study_year=5 WHERE user_id=1"));
        assertThrows(Exception.class, () -> jdbc.update("INSERT INTO campus.event_study_years VALUES(1,5)"));
    }
}
