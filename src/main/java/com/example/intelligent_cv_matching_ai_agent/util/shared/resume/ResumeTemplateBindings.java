package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class ResumeTemplateBindings {

    public static final String FEATURE = "CV_TEMPLATE_BINDINGS";

    private static final int DEFAULT_SUGGESTIONS = 30;

    private static final int MAX_FRAGMENT_LENGTH = 240;

    private static final Pattern TOKEN = Pattern.compile("\\{\\{[^}]+}}");

    private static final Pattern CUSTOM_FIELD = Pattern.compile("custom:([\\p{L}\\p{N} _-]{1,60})");

    public record Row(
        int slide,
        int paragraph,
        String text
    ) {
    }

    public record Suggestion(
        int slide,
        int paragraph,
        String fragment,
        String field
    ) {
    }

    private record RowKey(
        int slide,
        int paragraph
    ) {
    }

    private record Range(
        int start,
        int end
    ) {

        boolean overlaps(
            Range other) {
            return start < other.end && end > other.start;
        }
    }

    private ResumeTemplateBindings() {
    }

    public static Set<String> fieldKeys() {
        return ResumeWordDocument.fieldsFor(Map.of()).keySet();
    }

    public static Map<String, Object> responseSchema() {
        return responseSchema(DEFAULT_SUGGESTIONS);
    }

    public static int suggestionLimit(
        Object configured) {
        return configured instanceof Number number && number.doubleValue() == number.intValue()
            && number.intValue() >= 1 && number.intValue() <= 100 ? number.intValue() : DEFAULT_SUGGESTIONS;
    }

    public static Map<String, Object> responseSchema(
        int limit) {
        var item = Map.of(
            "type",
            "object",
            "properties",
            Map.of(
                "slide",
                Map.of("type", "integer"),
                "paragraph",
                Map.of("type", "integer"),
                "fragment",
                Map.of("type", "string", "maxLength", MAX_FRAGMENT_LENGTH),
                "field",
                Map.of("type", "string")
            ),
            "required",
            List.of("slide", "paragraph", "fragment", "field"),
            "additionalProperties",
            false
        );
        return Map.of(
            "type",
            "object",
            "properties",
            Map.of("suggestions", Map.of("type", "array", "items", item, "maxItems", limit)),
            "required",
            List.of("suggestions"),
            "additionalProperties",
            false
        );
    }

    public static void validateRows(
        List<Row> rows) {
        if (rows == null || rows.size() > 240) {
            throw ApiException.badRequest("At most 240 text paragraphs can be analyzed at once");
        }
        var seen = new java.util.HashSet<RowKey>();
        int total = 0;
        for (Row row : rows) {
            if (row == null || row.slide() < 0 || row.slide() >= 50 || row.paragraph() < 0 || row.paragraph() > 10_000
                || row.text() == null || row.text().length() > 3000
                || !seen.add(new RowKey(row.slide(), row.paragraph()))) {
                throw ApiException.badRequest("Invalid PowerPoint text paragraph");
            }
            total += row.text().length();
        }
        if (total > 38_000) {
            throw ApiException.badRequest("Select fewer PowerPoint slides or text paragraphs for AI suggestions");
        }
    }

    public static List<Suggestion> checkedSuggestions(
        List<Row> rows,
        Object output) {
        return checkedSuggestions(rows, output, DEFAULT_SUGGESTIONS);
    }

    public static List<Suggestion> checkedSuggestions(
        List<Row> rows,
        Object output,
        int limit) {
        if (!(output instanceof List<?> proposed)) {
            return List.of();
        }
        var sources = new LinkedHashMap<RowKey, String>();
        rows.forEach(row -> sources.put(new RowKey(row.slide(), row.paragraph()), row.text()));
        var used = new LinkedHashMap<RowKey, List<Range>>();
        var result = new ArrayList<Suggestion>();
        var fields = fieldKeys();
        for (Object entry : proposed) {
            if (result.size() >= limit) {
                break;
            }
            if (!(entry instanceof Map<?, ?> item) || !(item.get("field") instanceof String field)
                || !(item.get("fragment") instanceof String fragment) || fragment.length() > MAX_FRAGMENT_LENGTH
                || TOKEN.matcher(fragment).find()) {
                continue;
            }
            int slide = nonnegativeInteger(item.get("slide"));
            int paragraph = nonnegativeInteger(item.get("paragraph"));
            var key = new RowKey(slide, paragraph);
            String row = sources.get(key);
            if (row == null) {
                continue;
            }
            if (fragment.isEmpty()) {
                fragment = row;
            }
            if (fragment.isBlank()) {
                continue;
            }
            int start = row.indexOf(fragment);
            if (start < 0 || start != row.lastIndexOf(fragment)) {
                continue;
            }
            if (!fields.contains(field)) {
                var custom = CUSTOM_FIELD.matcher(field);
                String prefix = row.substring(0, start).stripTrailing();
                if (!custom.matches() || !prefix.endsWith(":")
                    || !prefix.substring(0, prefix.length() - 1).strip().equalsIgnoreCase(custom.group(1))) {
                    continue;
                }
            }
            var range = new Range(start, start + fragment.length());
            var occupied = used.computeIfAbsent(key, ignored -> new ArrayList<>());
            if (TOKEN.matcher(row).results().anyMatch(token -> range.overlaps(new Range(token.start(), token.end())))
                || occupied.stream().anyMatch(range::overlaps)) {
                continue;
            }
            occupied.add(range);
            result.add(new Suggestion(slide, paragraph, fragment, field));
        }
        return List.copyOf(result);
    }

    private static int nonnegativeInteger(
        Object value) {
        if (value instanceof Number number && number.doubleValue() == number.intValue() && number.intValue() >= 0) {
            return number.intValue();
        }
        return -1;
    }
}
