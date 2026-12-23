package com.example.intelligent_cv_matching_ai_agent.ai;

import com.example.intelligent_cv_matching_ai_agent.config.shared.SharedAiPromptMigration;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the shared prompt migration against a disposable database, never the application's database. */
@Testcontainers(disabledWithoutDocker = true)
class SharedAiPromptMigrationIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
        DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-bookworm").asCompatibleSubstituteFor("postgres")
    );

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateWithLocalEdit() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()).load()
            .migrate();
        jdbc = new JdbcTemplate(
            new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        );
        // A prompt edited in Admin before the shared prompts arrive.
        jdbc.update(
            "INSERT INTO ai_prompt_templates(feature_code,name,system_prompt,user_prompt_template,version,is_active) "
                + "VALUES('JOB_ATS','Local edit','Local system','Local user',7,true)"
        );
        migrate();
    }

    private static void migrate() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .javaMigrations(new SharedAiPromptMigration()).load().migrate();
    }

    @Test
    void activatesEverySharedPromptFromItsMarkdownFiles() {
        List<Map<String, Object>> active = jdbc.queryForList(
            "SELECT feature_code,system_prompt,user_prompt_template FROM ai_prompt_templates WHERE is_active "
                + "AND feature_code NOT IN ('CV_JD_ANALYSIS','CV_JD_FACT_ORDER','CV_TEMPLATE_BINDINGS') "
                + "ORDER BY feature_code"
        );

        assertEquals(14, active.size());
        for (Map<String, Object> row : active) {
            String code = row.get("feature_code").toString();
            assertFalse(row.get("system_prompt").toString().isBlank(), code);
            assertFalse(row.get("user_prompt_template").toString().isBlank(), code);
        }
        assertEquals(
            1,
            jdbc.queryForObject(
                "SELECT count(*) FROM ai_prompt_templates WHERE feature_code='CV_ANALYZE' AND version=1 AND is_active",
                Integer.class
            )
        );
    }

    @Test
    void keepsAnAdminEditRestorableBehindTheSharedVersion() {
        List<Map<String, Object>> versions = jdbc.queryForList(
            "SELECT version,is_active,system_prompt FROM ai_prompt_templates WHERE feature_code='JOB_ATS' "
                + "ORDER BY version"
        );

        assertEquals(2, versions.size());
        assertEquals(7, versions.get(0).get("version"));
        assertEquals(false, versions.get(0).get("is_active"));
        assertEquals("Local system", versions.get(0).get("system_prompt"));
        assertEquals(8, versions.get(1).get("version"));
        assertEquals(true, versions.get(1).get("is_active"));
    }

    @Test
    void addsNoVersionWhenTheActivePromptAlreadyMatches() {
        jdbc.update("DELETE FROM flyway_schema_history WHERE version IS NULL");
        Integer before = jdbc.queryForObject("SELECT count(*) FROM ai_prompt_templates", Integer.class);

        migrate();

        assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM ai_prompt_templates", Integer.class));
    }
}
