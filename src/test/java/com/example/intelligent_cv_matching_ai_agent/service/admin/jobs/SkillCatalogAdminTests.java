package com.example.intelligent_cv_matching_ai_agent.service.admin.jobs;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillRubric;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;
import static org.assertj.core.api.Assertions.*;

class SkillCatalogAdminTests {

    @TempDir
    Path directory;

    @Test
    void reportsUnknownSkillsAndAppliesFileEditsWithoutRestart() throws Exception {
        var originalCatalog = SkillCatalog.get();
        var originalRubrics = SkillRubric.get();
        try {
            var service = new SkillCatalogAdminService(directory.toString());
            service.load();
            var job = fields("parsed_requirements", "Experience with React and NovaQueue", "raw_content_hash", "jd");
            assertThat(codes(JobSkillDiagnostics.forJob(job), "NovaQueue")).contains("POSSIBLE_UNKNOWN_SKILL");

            String id = "novaqueue";
            service.saveSkill(
                id,
                fields(
                    "name",
                    "NovaQueue",
                    "domain",
                    "GENERAL",
                    "type",
                    "TECHNOLOGY",
                    "aliases",
                    List.of("Nova Queue"),
                    "version",
                    SkillCatalog.get().version(),
                    "create",
                    true
                ),
                false
            );
            assertThat(Files.readString(directory.resolve("skills/catalog.json"))).contains("novaqueue");
            assertThat(codes(JobSkillDiagnostics.forJob(job), "NovaQueue")).containsExactly("RUBRIC_FALLBACK");

            String oldVersion = SkillRubric.get().rubricVersion();
            var levels = SkillRubric.get().defaultRubric().levels().stream()
                .map(level -> fields("description", level.description(), "indicators", level.indicators())).toList();
            service.saveRubric(id, fields("version", oldVersion, "levels", levels), false);
            assertThat(SkillRubric.get().rubricVersion()).isNotEqualTo(oldVersion);
            assertThat(Files.readString(directory.resolve("catalogs/skill-rubric.json"))).contains("novaqueue");
            assertThatThrownBy(() -> service.saveRubric(id, fields("version", oldVersion), true))
                .isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> service.saveSkill(id, fields("version", SkillCatalog.get().version()), true))
                .isInstanceOf(ApiException.class);

            job.putAll(
                fields(
                    "skill_proficiency_status",
                    "COMPLETED",
                    "skill_proficiency_analysis",
                    fields(
                        "rubric_version",
                        SkillRubric.get().rubricVersion(),
                        "catalog_version",
                        SkillCatalog.get().version(),
                        "source_hash",
                        "jd",
                        "results",
                        List.of(fields("skill_id", id, "skill_name", "NovaQueue", "status", "NOT_ASSESSED"))
                    )
                )
            );
            assertThat(codes(JobSkillDiagnostics.forJob(job), "NovaQueue")).containsExactly("AI_OMITTED");

            service.saveRubric(id, fields("version", SkillRubric.get().rubricVersion()), true);
            service.saveSkill(id, fields("version", SkillCatalog.get().version()), true);
            service.load();
            assertThat(SkillCatalog.get().resolve("NovaQueue")).isEmpty();
            assertThat(SkillRubric.get().skillRubrics()).doesNotContainKey(id);
        } finally {
            SkillCatalog.use(originalCatalog);
            SkillRubric.use(originalRubrics);
        }
    }

    private static List<String> codes(
        Map<String, Object> diagnostics,
        String name) {
        return array(diagnostics.get("issues")).stream()
            .map(com.example.intelligent_cv_matching_ai_agent.util.shared.Values::object)
            .filter(row -> name.equals(row.get("skillName"))).map(row -> text(row.get("code"))).toList();
    }
}
