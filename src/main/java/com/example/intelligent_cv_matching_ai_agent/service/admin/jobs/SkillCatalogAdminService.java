package com.example.intelligent_cv_matching_ai_agent.service.admin.jobs;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillRubric;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

@Service
public class SkillCatalogAdminService {

    private static final String CURATED = "skills/catalog.json";

    private static final String IMPORTED = "skills/imported-catalog.json";

    private static final String RUBRICS = "catalogs/skill-rubric.json";

    private final JsonMapper mapper = JsonMapper.builder().build();

    private final Path directory;

    public SkillCatalogAdminService(
        @Value("${app.jobs.skill-data-directory:}")
        String configuredDirectory) {
        Path source = Path.of("src/main/resources");
        this.directory = (configuredDirectory.isBlank()
            ? Files.isRegularFile(source.resolve(CURATED)) ? source : Path.of("skill-data")
            : Path.of(configuredDirectory)).toAbsolutePath().normalize();
    }

    @PostConstruct
    void load() throws IOException {
        SkillCatalog.use(SkillCatalog.read(read(CURATED), read(IMPORTED)));
        SkillRubric.use(SkillRubric.read(read(RUBRICS)));
    }

    public synchronized Map<String, Object> list(
        String search) {
        String filter = SkillCatalog.fold(search);
        var rubrics = SkillRubric.get().skillRubrics();
        var skills = SkillCatalog.get().skills().stream()
            .filter(skill -> SkillCatalog.fold(skill.name()).contains(filter) || skill.id().contains(filter))
            .sorted(java.util.Comparator.comparing(SkillCatalog.Skill::name, String.CASE_INSENSITIVE_ORDER)).limit(100)
            .map(skill -> fields("id", skill.id(), "name", skill.name(), "hasRubric", rubrics.containsKey(skill.id())))
            .toList();
        return fields("skills", skills);
    }

    public synchronized Map<String, Object> editor(
        String id)
        throws IOException {
        var current = SkillCatalog.get().byId(id);
        var entries = object(document(RUBRICS).get("skillRubrics"));
        var rubric = entries.get(id);
        var fallback = SkillRubric.get().select(id, current.map(SkillCatalog.Skill::domain).orElse("GENERAL"));
        return fields(
            "skill",
            current.orElse(null),
            "rubric",
            rubric,
            "template",
            fallback.levels(),
            "skillVersion",
            SkillCatalog.get().version(),
            "rubricVersion",
            SkillRubric.get().rubricVersion()
        );
    }

    public synchronized void saveSkill(
        String id,
        Map<String, Object> request,
        boolean delete)
        throws IOException {
        requireId(id);
        requireVersion(request, SkillCatalog.get().version());
        byte[] curated = read(CURATED);
        byte[] imported = read(IMPORTED);
        requireVersion(request, SkillCatalog.read(curated, imported).version());
        var curatedDocument = document(curated);
        var importedDocument = document(imported);
        boolean inCurated = index(curatedDocument, id) >= 0;
        boolean inImported = index(importedDocument, id) >= 0;
        if (inCurated && inImported)
            throw ApiException.conflict("Skill is shared by both catalog files and must be edited in source");
        if (Boolean.TRUE.equals(request.get("create")) && (inCurated || inImported))
            throw ApiException.conflict("A skill with that ID already exists");
        String file = inImported ? IMPORTED : CURATED;
        var doc = inImported ? importedDocument : curatedDocument;
        int index = index(doc, id);
        var skills = new ArrayList<Object>(array(doc.get("skills")));
        if (delete) {
            if (index < 0)
                throw ApiException.notFound("Skill not found");
            if (SkillRubric.get().skillRubrics().containsKey(id))
                throw ApiException.conflict("Delete the skill-specific rubric before deleting this skill");
            skills.remove(index);
        } else {
            var skill = index < 0
                ? fields(
                    "id",
                    id,
                    "ambiguousAliases",
                    List.of(),
                    "contextPattern",
                    "",
                    "recognitionPatterns",
                    List.of(),
                    "relatedSkills",
                    List.of(),
                    "learningTopics",
                    List.of(),
                    "sourceReferences",
                    List.of()
                )
                : new LinkedHashMap<>(object(skills.get(index)));
            skill.put("name", required(request, "name", 100));
            skill.put("domain", required(request, "domain", 80));
            skill.put("type", required(request, "type", 30));
            if (!(request.get("aliases") instanceof List<?> aliases) || aliases.size() > 100
                || aliases.stream().anyMatch(alias -> !(alias instanceof String))) {
                throw ApiException.badRequest("Aliases must be a list of up to 100 strings");
            }
            skill.put("aliases", aliases);
            if (index < 0)
                skills.add(skill);
            else
                skills.set(index, skill);
        }
        doc.put("skills", skills);
        byte[] updated = serialize(doc);
        SkillCatalog catalog;
        try {
            catalog = SkillCatalog.read(inImported ? curated : updated, inImported ? updated : imported);
        } catch (RuntimeException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw ApiException.badRequest("Invalid skill catalog: " + cause.getMessage());
        }
        write(file, updated);
        SkillCatalog.use(catalog);
    }

    public synchronized void saveRubric(
        String id,
        Map<String, Object> request,
        boolean delete)
        throws IOException {
        requireId(id);
        requireVersion(request, SkillRubric.get().rubricVersion());
        byte[] current = read(RUBRICS);
        requireVersion(request, SkillRubric.read(current).rubricVersion());
        var doc = document(current);
        var rubrics = new LinkedHashMap<>(object(doc.get("skillRubrics")));
        if (delete) {
            if (rubrics.remove(id) == null)
                throw ApiException.notFound("Skill rubric not found");
        } else {
            var skill = SkillCatalog.get().byId(id).orElseThrow(() -> ApiException.notFound("Skill not found"));
            var levels = array(request.get("levels"));
            var labels = SkillRubric.get().defaultRubric().levels();
            if (levels.size() != labels.size())
                throw ApiException.badRequest("Supply descriptions and indicators for all five levels");
            var updated = new ArrayList<Map<String, Object>>();
            for (int level = 0; level < labels.size(); level++) {
                var input = object(levels.get(level));
                var indicators = array(input.get("indicators"));
                if (indicators.isEmpty() || indicators.size() > 30 || indicators.stream()
                    .anyMatch(item -> !(item instanceof String value) || value.isBlank() || value.length() > 500)) {
                    throw ApiException.badRequest("Each level needs 1 to 30 indicators of up to 500 characters");
                }
                updated.add(
                    fields(
                        "level",
                        level,
                        "label",
                        labels.get(level).label(),
                        "description",
                        required(input, "description", 1000),
                        "indicators",
                        indicators
                    )
                );
            }
            var rubric = new LinkedHashMap<>(object(rubrics.get(id)));
            rubric.putAll(
                fields(
                    "skillId",
                    id,
                    "skillName",
                    skill.name(),
                    "catalogDomain",
                    skill.domain(),
                    "type",
                    skill.type(),
                    "levels",
                    updated
                )
            );
            rubrics.put(id, rubric);
        }
        doc.put("skillRubrics", rubrics);
        doc.put("rubricVersion", "admin-" + UUID.randomUUID());
        byte[] updated = serialize(doc);
        SkillRubric catalog;
        try {
            catalog = SkillRubric.read(updated);
        } catch (RuntimeException failure) {
            throw ApiException.badRequest("Invalid skill rubric: " + failure.getMessage());
        }
        write(RUBRICS, updated);
        SkillRubric.use(catalog);
    }

    private static void requireId(
        String id) {
        if (id.length() > 100 || !id.matches("[a-z0-9][a-z0-9-]*"))
            throw ApiException.badRequest("Invalid skill ID");
    }

    private static void requireVersion(
        Map<String, Object> request,
        String current) {
        if (!current.equals(request.get("version")))
            throw ApiException.conflict("The JSON catalog changed. Reload the editor before saving.");
    }

    private static int index(
        Map<String, Object> doc,
        String id) {
        var skills = array(doc.get("skills"));
        for (int index = 0; index < skills.size(); index++) {
            if (id.equals(object(skills.get(index)).get("id")))
                return index;
        }
        return -1;
    }

    private Map<String, Object> document(
        String file)
        throws IOException {
        return document(read(file));
    }

    private Map<String, Object> document(
        byte[] content) {
        return mapper.readValue(content, new TypeReference<Map<String, Object>>() {
        });
    }

    private byte[] serialize(
        Map<String, Object> document) {
        return (mapper.writerWithDefaultPrettyPrinter().writeValueAsString(document) + "\n")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private byte[] read(
        String file)
        throws IOException {
        Path target = directory.resolve(file);
        if (Files.exists(target))
            return Files.readAllBytes(target);
        try (var input = SkillCatalogAdminService.class.getResourceAsStream("/" + file)) {
            if (input == null)
                throw new IOException("Missing bundled skill data: " + file);
            return input.readAllBytes();
        }
    }

    private void write(
        String file,
        byte[] content)
        throws IOException {
        Path target = directory.resolve(file);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".skill-data-", ".json");
        try {
            Files.write(temp, content);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
