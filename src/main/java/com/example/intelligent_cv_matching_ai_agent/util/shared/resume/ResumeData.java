package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import java.time.LocalDate;
import java.util.*;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.array;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.object;

/**
 * A small, explicit document schema; clients edit extracted content before
 * confirming it.
 */
public final class ResumeData {

    private static final int MAX_AVATAR_LENGTH = 250_000;

    private static final java.util.regex.Pattern EMBEDDED_AVATAR =
        java.util.regex.Pattern.compile("data:image/jpeg;base64,/9j/[A-Za-z0-9+/]*={0,2}");

    private ResumeData() {
    }

    public static Map<String, Object> withSkillGroupLabels(
        Map<String, Object> data,
        boolean english) {
        Map<String, String> categories = new HashMap<>();
        var presentation = object(data.get("frontend_fields"));
        for (Object value : array(presentation.get("detailedSkills"))) {
            var skill = object(value);
            if (skill.get("name") instanceof String name && skill.get("category") instanceof String category) {
                categories.put(name, category);
            }
        }
        if (categories.isEmpty())
            return data;
        Map<String, List<String>> groups = new LinkedHashMap<>();
        List<Object> entries = new ArrayList<>();
        for (Object value : array(data.get("skills"))) {
            Object name = object(value).get("name");
            String category = name instanceof String skill ? categories.getOrDefault(skill, "") : "";
            switch (category) {
                case "soft", "technical", "tool" ->
                    groups.computeIfAbsent(category, key -> new ArrayList<>()).add((String) name);
                default -> entries.add(value);
            }
        }
        if (groups.isEmpty())
            return data;
        groups.forEach(
            (
                category,
                skills) -> {
                String label = switch (category) {
                    case "soft" -> english ? "Soft skills" : "Kỹ năng mềm";
                    case "technical" -> english ? "Technical skills" : "Kỹ năng chuyên môn";
                    default -> english ? "Tools" : "Công cụ";
                };
                entries.add(Map.of("name", label + ":", "group_members", List.copyOf(skills)));
            }
        );
        Map<String, Object> display = new LinkedHashMap<>(data);
        display.put("skills", entries);
        return display;
    }

    public static List<String> languageSkillNames(
        Map<String, Object> data) {
        SkillCatalog catalog = SkillCatalog.get();
        return array(object(data.get("frontend_fields")).get("languages")).stream().map(row -> object(row).get("name"))
            .filter(String.class::isInstance).map(String.class::cast).map(String::strip)
            .filter(name -> name.length() <= 150 && name.codePoints().anyMatch(Character::isLetter))
            .map(
                name -> catalog.resolve(name).filter(skill -> skill.type().equals("LANGUAGE"))
                    .map(SkillCatalog.Skill::name).orElse(name)
            ).distinct().toList();
    }

    private static final Map<String, List<String>> SECTIONS = Map.of(
        "experience",
        List.of(
            "id",
            "company_name",
            "job_title",
            "location",
            "start_date",
            "end_date",
            "is_current",
            "description",
            "display_start_date",
            "display_end_date",
            "highlights"
        ),
        "education",
        List.of(
            "id",
            "school_name",
            "degree",
            "major",
            "gpa",
            "start_date",
            "end_date",
            "description",
            "display_start_date",
            "display_end_date",
            "highlights"
        ),
        "projects",
        List.of("id", "project_name", "role", "description", "technologies", "project_url", "start_date", "end_date"),
        "certifications",
        List.of("id", "name", "issuer", "issue_date", "expiry_date", "credential_url", "display_date"),
        "skills",
        List.of("name", "skill_id", "proficiency_level", "years_experience")
    );

    public static Map<String, Object> normalize(
        Map<String, Object> source) {
        if (source == null)
            throw ApiException.badRequest("structured_data is required");

        Map<String, Object> result = new LinkedHashMap<>();

        for (String name : List.of("full_name", "email", "phone", "location", "summary", "position")) {
            Object value = source.get(name);

            if (value != null)
                result.put(name, text(value, name, name.equals("summary") ? 20_000 : 500));
        }

        if (source.containsKey("frontend_fields")) {
            if (!(source.get("frontend_fields") instanceof Map<?, ?> fields)) {
                throw ApiException.badRequest("frontend_fields must be an object");
            }
            Map<String, Object> preserved = new LinkedHashMap<>();
            for (String key : List.of(
                "website",
                "linkedin",
                "github",
                "detailedSkills",
                "softSkills",
                "languages",
                "awards",
                "interests",
                "references",
                "activities",
                "dob",
                "powerPointFormTemplateId"
            )) {
                if (fields.containsKey(key)) {
                    preserved.put(key, presentationValue(fields.get(key), 0));
                }
            }
            if (fields.containsKey("powerPointFields")) {
                preserved.put("powerPointFields", normalizePowerPointFields(fields.get("powerPointFields")));
            }
            if (fields.get("avatarUrl") != null) {
                String avatar = text(fields.get("avatarUrl"), "CV photo", MAX_AVATAR_LENGTH);
                if (avatar.regionMatches(true, 0, "data:", 0, 5) && !isEmbeddedAvatar(avatar)) {
                    throw ApiException.badRequest("Invalid CV photo");
                }
                preserved.put("avatarUrl", avatar);
            }
            result.put("frontend_fields", preserved);
        }

        SECTIONS.forEach(
            (
                section,
                columns) -> {
                Object raw = source.getOrDefault(section, List.of());
                if (!(raw instanceof List<?> entries) || entries.size() > 100)
                    throw ApiException.badRequest(section + " must be an array of at most 100 entries");

                List<Map<String, Object>> normalized = new ArrayList<>();

                for (Object entry : entries) {
                    if (section.equals("skills") && entry instanceof String name)
                        entry = Map.of("name", name);

                    if (!(entry instanceof Map<?, ?> item))
                        throw ApiException.badRequest("Invalid " + section + " entry");

                    Map<String, Object> row = new LinkedHashMap<>();

                    for (String col : columns) {
                        Object value = item.get(col);

                        if (value == null || value instanceof String s && s.isBlank())
                            continue;

                        if (col.startsWith("display_") && col.endsWith("date")) {
                            row.put(col, text(value, col, 50));
                        } else if (col.equals("highlights")) {
                            if (!(value instanceof List<?> list) || list.size() > 100) {
                                throw ApiException.badRequest("highlights must be an array of at most 100 entries");
                            }
                            row.put(col, list.stream().map(itemValue -> text(itemValue, col, 20_000)).toList());
                        } else if (col.endsWith("_date")) {
                            try {
                                row.put(col, LocalDate.parse(value.toString()).toString());
                            } catch (Exception ex) {
                                throw ApiException.badRequest(col + " must be YYYY-MM-DD");
                            }
                        } else if (col.equals("skill_id")) {
                            try {
                                row.put(col, UUID.fromString(value.toString()).toString());
                            } catch (Exception ex) {
                                throw ApiException.badRequest("Invalid skill_id");
                            }
                        } else if (col.equals("is_current")) {
                            if (!(value instanceof Boolean))
                                throw ApiException.badRequest("is_current must be boolean");

                            row.put(col, value);
                        } else if (col.equals("years_experience")) {
                            if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                                || number.doubleValue() < 0 || number.doubleValue() > 99)
                                throw ApiException.badRequest("years_experience must be between 0 and 99");

                            row.put(col, value);
                        } else if (col.equals("technologies")) {
                            if (!(value instanceof List<?> list) || list.size() > 100)
                                throw ApiException.badRequest("technologies must be an array");

                            row.put(col, list.stream().map(v -> text(v, col, 150)).toList());
                        } else
                            row.put(
                                col,
                                text(
                                    value,
                                    col,
                                    col.equals("description") ? 20_000 : col.equals("proficiency_level") ? 50 : 255
                                )
                            );
                    }

                    if (item.containsKey("list_values")) {
                        row.put("list_values", normalizeListValues(item.get("list_values")));
                    }
                    if ((section.equals("certifications") || section.equals("skills")) && !row.containsKey("name"))
                        throw ApiException.badRequest(section + " requires name");
                    if (section.equals("experience") && Boolean.TRUE.equals(row.get("is_current"))
                        && row.containsKey("end_date"))
                        throw ApiException.badRequest("Current experience must not have end_date");

                    orderedDates(row, "start_date", "end_date");
                    orderedDates(row, "issue_date", "expiry_date");
                    normalized.add(row);
                }

                result.put(section, normalized);
            }
        );

        return result;
    }

    private static Map<String, String> normalizeListValues(
        Object value) {
        if (!(value instanceof Map<?, ?> fields) || fields.size() > 30) {
            throw ApiException.badRequest("Invalid custom list values");
        }
        var result = new LinkedHashMap<String, String>();
        for (var field : fields.entrySet()) {
            if (!(field.getKey() instanceof String id) || !id.matches("[0-9a-f]{8}")) {
                throw ApiException.badRequest("Invalid custom list field ID");
            }
            String content = text(field.getValue(), "Custom list field value", 255);
            if (!content.isBlank()) {
                result.put(id, content);
            }
        }
        return result;
    }

    /** Preserve bounded presentation data without weakening the canonical CV schema. */
    public static boolean isEmbeddedAvatar(
        String value) {
        if (value.length() > MAX_AVATAR_LENGTH || !EMBEDDED_AVATAR.matcher(value).matches()) {
            return false;
        }
        try {
            byte[] jpeg = Base64.getDecoder().decode(value.substring(value.indexOf(',') + 1));
            return jpeg.length > 4 && jpeg[jpeg.length - 2] == (byte) 0xff && jpeg[jpeg.length - 1] == (byte) 0xd9;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static Map<String, Object> normalizePowerPointFields(
        Object value) {
        if (!(value instanceof Map<?, ?> templates) || templates.size() > 100) {
            throw ApiException.badRequest("Invalid PowerPoint template fields");
        }
        var result = new LinkedHashMap<String, Object>();
        for (var entry : templates.entrySet()) {
            String template = text(entry.getKey(), "PowerPoint template", 36);
            if (!template.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
                throw ApiException.badRequest("Invalid PowerPoint template ID");
            }
            if (!(entry.getValue() instanceof Map<?, ?> fields) || fields.size() > 220) {
                throw ApiException.badRequest("Invalid PowerPoint template fields");
            }
            var values = new LinkedHashMap<String, String>();
            for (var field : fields.entrySet()) {
                String name = text(field.getKey(), "PowerPoint field name", 67);
                if (!ResumeWordDocument.allowsTemplateValue(name)) {
                    throw ApiException.badRequest("Invalid custom PowerPoint field");
                }
                values.put(name, text(field.getValue(), "PowerPoint field value", 2000));
            }
            result.put(template, values);
        }
        return result;
    }

    private static Object presentationValue(
        Object value,
        int depth) {
        if (depth > 4) {
            throw ApiException.badRequest("CV presentation fields are nested too deeply");
        }
        if (value == null || value instanceof Boolean) {
            return value;
        }
        if (value instanceof String) {
            return text(value, "CV presentation field", 20_000);
        }
        if (value instanceof Number number) {
            if (!Double.isFinite(number.doubleValue())) {
                throw ApiException.badRequest("CV presentation number must be finite");
            }
            return number;
        }
        if (value instanceof List<?> list && list.size() <= 100) {
            return list.stream().map(item -> presentationValue(item, depth + 1)).toList();
        }
        if (value instanceof Map<?, ?> map && map.size() <= 30) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = text(entry.getKey(), "CV presentation key", 100);
                result.put(key, presentationValue(entry.getValue(), depth + 1));
            }
            return result;
        }
        throw ApiException.badRequest("Invalid CV presentation field");
    }

    private static void orderedDates(
        Map<String, Object> row,
        String start,
        String end) {
        if (row.containsKey(start) && row.containsKey(end)
            && LocalDate.parse(row.get(end).toString()).isBefore(LocalDate.parse(row.get(start).toString())))
            throw ApiException.badRequest(end + " must not precede " + start);
    }

    public static String text(
        Object value,
        String name,
        int max) {
        if (!(value instanceof String s) || s.length() > max || s.indexOf('\0') >= 0)
            throw ApiException.badRequest(name + " must be a string of at most " + max + " characters");

        return s.strip();
    }
}
