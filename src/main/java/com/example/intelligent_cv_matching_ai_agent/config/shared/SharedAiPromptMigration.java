package com.example.intelligent_cv_matching_ai_agent.config.shared;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.migration.Context;
import org.flywaydb.core.api.migration.JavaMigration;
import org.springframework.stereotype.Component;

/**
 * Applies the team's shared AI prompts from {@code src/main/resources/ai-prompts/active/<FEATURE>/}.
 *
 * <p>
 * Each feature folder holds {@code name.txt}, {@code system.md} and {@code user.md}. This is a repeatable Flyway
 * migration whose checksum covers every file, so it runs again whenever a prompt file changes. For each feature it
 * adds a new active version only when the active prompt text differs; earlier versions, including prompts edited in
 * Admin, stay available for restore.
 */
@Component
public class SharedAiPromptMigration implements JavaMigration {

    static final String ROOT = "/ai-prompts/active/";

    static final List<String> FEATURES = List.of(
        "APPLICATION_EMAIL",
        "APPLICATION_REVIEW",
        "ASSESSMENT_GENERATE",
        "CAREER_CHAT",
        "CV_AI_SUPPORT",
        "CV_ANALYZE",
        "CV_BUILD",
        "CV_PARSE",
        "CV_PROFILE_ALIGNMENT",
        "JD_SKILL_PROFICIENCY",
        "JOB_ATS",
        "JOB_MATCH_RERANK",
        "JOB_REQUIREMENT_EVIDENCE",
        "ROADMAP_GENERATE",
        "SALARY_ESTIMATE"
    );

    record SharedPrompt(
        String featureCode,
        String name,
        String systemPrompt,
        String userPromptTemplate
    ) {
    }

    @Override
    public MigrationVersion getVersion() {
        return null;
    }

    @Override
    public String getDescription() {
        return "shared ai prompts";
    }

    @Override
    public Integer getChecksum() {
        CRC32 checksum = new CRC32();

        for (SharedPrompt prompt : prompts()) {
            for (String part : List
                .of(prompt.featureCode(), prompt.name(), prompt.systemPrompt(), prompt.userPromptTemplate())) {
                checksum.update(part.getBytes(StandardCharsets.UTF_8));
                checksum.update(0);
            }
        }
        return (int) checksum.getValue();
    }

    @Override
    public boolean canExecuteInTransaction() {
        return true;
    }

    @Override
    public void migrate(
        Context context)
        throws SQLException {
        Connection connection = context.getConnection();

        for (SharedPrompt prompt : prompts()) {
            apply(connection, prompt);
        }
    }

    static List<SharedPrompt> prompts() {
        return FEATURES.stream().map(SharedAiPromptMigration::load).toList();
    }

    private static SharedPrompt load(
        String featureCode) {
        return new SharedPrompt(
            featureCode,
            read(featureCode, "name.txt"),
            read(featureCode, "system.md"),
            read(featureCode, "user.md")
        );
    }

    private static String read(
        String featureCode,
        String file) {
        String path = ROOT + featureCode + "/" + file;

        try (InputStream resource = SharedAiPromptMigration.class.getResourceAsStream(path)) {
            if (resource == null) {
                throw new IllegalStateException("Missing shared AI prompt file " + path);
            }
            String text = new String(resource.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
            if (text.isEmpty()) {
                throw new IllegalStateException("Shared AI prompt file is empty: " + path);
            }
            return text;
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read shared AI prompt file " + path, failure);
        }
    }

    private static void apply(
        Connection connection,
        SharedPrompt prompt)
        throws SQLException {
        try (PreparedStatement lock = connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?))")) {
            lock.setString(1, "ai_prompt_templates:" + prompt.featureCode());
            lock.execute();
        }

        try (PreparedStatement active = connection.prepareStatement(
            "SELECT system_prompt, user_prompt_template FROM ai_prompt_templates "
                + "WHERE feature_code = ? AND is_active ORDER BY version DESC LIMIT 1"
        )) {
            active.setString(1, prompt.featureCode());

            try (ResultSet row = active.executeQuery()) {
                if (row.next() && same(row.getString("system_prompt"), prompt.systemPrompt())
                    && same(row.getString("user_prompt_template"), prompt.userPromptTemplate())) {
                    return;
                }
            }
        }

        try (PreparedStatement deactivate = connection.prepareStatement(
            "UPDATE ai_prompt_templates SET is_active = false, updated_at = now() "
                + "WHERE feature_code = ? AND is_active"
        )) {
            deactivate.setString(1, prompt.featureCode());
            deactivate.executeUpdate();
        }

        try (PreparedStatement insert = connection.prepareStatement(
            "INSERT INTO ai_prompt_templates(feature_code, name, system_prompt, user_prompt_template, version, "
                + "is_active) SELECT ?, ?, ?, ?, COALESCE(MAX(version), 0) + 1, true "
                + "FROM ai_prompt_templates WHERE feature_code = ?"
        )) {
            insert.setString(1, prompt.featureCode());
            insert.setString(2, prompt.name());
            insert.setString(3, prompt.systemPrompt());
            insert.setString(4, prompt.userPromptTemplate());
            insert.setString(5, prompt.featureCode());
            insert.executeUpdate();
        }
    }

    private static boolean same(
        String stored,
        String shared) {
        return Objects.toString(stored, "").replace("\r\n", "\n").strip().equals(shared);
    }
}
