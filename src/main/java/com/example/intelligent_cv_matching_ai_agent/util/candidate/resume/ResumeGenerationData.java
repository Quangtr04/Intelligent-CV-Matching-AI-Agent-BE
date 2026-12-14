package com.example.intelligent_cv_matching_ai_agent.util.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class ResumeGenerationData {

    public static final List<String> PRESENTATION_SECTIONS = List.of("awards", "languages");

    public static final List<String> SECTIONS =
        List.of("experience", "education", "skills", "projects", "certifications");

    private static final List<String> JD_TEXT = List.of("job_title", "company", "job_level", "required_experience");

    private static final List<String> JD_LISTS = List.of(
        "required_skills",
        "preferred_skills",
        "education",
        "responsibilities",
        "technical_requirements",
        "soft_skills",
        "other_requirements"
    );

    private ResumeGenerationData() {
    }

    public static Map<String, Object> analysis(
        Map<String, Object> output,
        Set<String> templateIds,
        int templateCount) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : JD_TEXT) {
            if (!(output.get(key) instanceof String value) || value.length() > 500 || value.indexOf('\0') >= 0) {
                throw invalid();
            }
            result.put(key, value.strip());
        }
        for (String key : JD_LISTS) {
            result.put(key, strings(output.get(key), 40, 1000));
        }
        if (text(result.get("job_title")).isBlank() && result.values().stream()
            .allMatch(value -> value instanceof List<?> list ? list.isEmpty() : text(value).isBlank())) {
            throw invalid();
        }
        var ranked = strings(output.get("template_ids"), 20, 36);
        if (ranked.isEmpty() || !templateIds.containsAll(ranked)) {
            throw invalid();
        }
        result.put("template_ids", ranked.stream().limit(templateCount).toList());
        return result;
    }

    private static List<String> strings(
        Object value,
        int maxItems,
        int maxLength) {
        if (!(value instanceof List<?> list) || list.size() > maxItems) {
            throw invalid();
        }
        Set<String> result = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > maxLength
                || text.indexOf('\0') >= 0) {
                throw invalid();
            }
            result.add(text.strip());
        }
        return List.copyOf(result);
    }

    public static Map<String, Object> tailor(
        Map<String, Object> facts,
        Map<String, Object> order) {
        Map<String, Object> result = new LinkedHashMap<>(facts);
        for (String section : SECTIONS) {
            List<?> rows = array(facts.get(section));
            Set<Integer> ranked = indices(order.get(section), rows.size());
            // Keep confirmed facts even when they are less relevant to the target job.
            for (int i = 0; i < rows.size(); i++) {
                ranked.add(i);
            }
            result.put(section, ranked.stream().map(rows::get).toList());
        }
        if (!(order.get("summary") instanceof String summary) || summary.isBlank() || summary.length() > 2000
            || summary.indexOf('\0') >= 0) {
            throw invalid();
        }
        result.put("summary", summary.strip());
        Map<String, Object> presentation = new LinkedHashMap<>(object(facts.get("frontend_fields")));
        for (String section : PRESENTATION_SECTIONS) {
            if (order.containsKey(section)) {
                List<?> rows = array(presentation.get(section));
                var ranked = indices(order.get(section), rows.size());
                for (int i = 0; i < rows.size(); i++) {
                    ranked.add(i);
                }
                presentation.put(section, ranked.stream().map(rows::get).toList());
            }
        }
        if (!presentation.isEmpty()) {
            result.put("frontend_fields", presentation);
        }
        return result;
    }

    private static Set<Integer> indices(
        Object value,
        int size) {
        if (!(value instanceof List<?> list) || list.size() > size) {
            throw invalid();
        }
        Set<Integer> indices = new LinkedHashSet<>();
        for (Object entry : list) {
            if (!(entry instanceof Integer index) || index < 0 || index >= size || !indices.add(index)) {
                throw invalid();
            }
        }
        return indices;
    }

    private static ApiException invalid() {
        return new ApiException(502, "AI returned invalid CV generation data. Please try again.");
    }
}
