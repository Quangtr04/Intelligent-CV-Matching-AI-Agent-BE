package com.example.intelligent_cv_matching_ai_agent.util.consultant.consultation;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

public final class CareerReportContent {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Set<String> LEVELS = Set.of("INTERN", "FRESHER", "JUNIOR", "MIDDLE", "SENIOR", "UNKNOWN");

    private CareerReportContent() {
    }

    public static Map<String, Object> normalize(
        Map<String, Object> input,
        boolean publishing) {
        Map<String, Object> result = ConsultationAdviceContent.object(
            input,
            "report",
            Set.of(
                "overview",
                "positions",
                "skillGaps",
                "application",
                "cv",
                "interview",
                "roadmap",
                "jobs",
                "conclusion"
            )
        );
        Map<String, Object> overview =
            section(result, "overview", "summary", "level", "strengths", "improvements", "readiness");
        choice(overview, "level", LEVELS);
        section(result, "application", "strategy", "priorityRoles", "companyTypes", "keywords", "negotiation", "risks");
        section(result, "cv", "additions", "revisions", "skills", "experience", "avoid");
        section(result, "interview", "knowledge", "topics", "softSkills", "tips");
        Map<String, Object> conclusion = section(result, "conclusion", "summary", "direction", "nextSteps", "message");
        if (publishing) {
            required(overview, "summary", "Candidate overview");
            required(conclusion, "direction", "Career direction");
        }

        for (Map<String, Object> position : rows(
            result,
            "positions",
            "title",
            "level",
            "fit",
            "fitPercent",
            "reason",
            "matchedSkills",
            "missingSkills",
            "priority",
            "salary"
        )) {
            Object salaryInput = position.remove("salary");
            Object fitInput = position.remove("fitPercent");
            normalizeTexts(position);
            choice(position, "level", LEVELS);
            choice(position, "priority", Set.of("APPLY_NOW", "PREPARE", "FUTURE"));
            if (publishing) {
                required(position, "title", "Position title");
            }
            if (fitInput != null) {
                position.put(
                    "fitPercent",
                    ConsultationAdviceContent.number(fitInput, "fitPercent", BigDecimal.valueOf(100))
                );
            }
            if (salaryInput != null) {
                Map<String, Object> salary = ConsultationAdviceContent.object(
                    salaryInput,
                    "salary",
                    Set.of("min", "max", "target", "currency", "period", "type", "location", "basis")
                );
                normalizeSalary(salary);
                if (!salary.isEmpty()) {
                    position.put("salary", salary);
                }
            }
        }

        for (Map<String, Object> skill : rows(
            result,
            "skillGaps",
            "name",
            "current",
            "target",
            "assessment",
            "priority",
            "notes",
            "method"
        )) {
            normalizeTexts(skill);
            choice(skill, "priority", Set.of("HIGH", "MEDIUM", "LOW"));
            choice(skill, "assessment", Set.of("BELOW_TARGET", "INSUFFICIENT_DATA"));
            if (publishing) {
                required(skill, "name", "Skill name");
                required(skill, "assessment", "Skill assessment status");
            }
        }
        for (Map<String, Object> phase : rows(
            result,
            "roadmap",
            "name",
            "duration",
            "goal",
            "skills",
            "actions",
            "outcome",
            "resources"
        )) {
            normalizeTexts(phase);
            if (publishing) {
                required(phase, "name", "Development phase name");
            }
        }
        for (Map<String, Object> job : rows(result, "jobs", "id", "title", "company", "location")) {
            normalizeTexts(job);
            required(job, "id", "Job ID");
            try {
                job.put("id", UUID.fromString(job.get("id").toString()).toString());
            } catch (IllegalArgumentException failure) {
                throw ApiException.badRequest("Job ID must be a UUID");
            }
        }
        if (JSON.writeValueAsString(result).length() > 100000) {
            throw ApiException.badRequest("Report content must not exceed 100000 characters");
        }
        return result;
    }

    private static void normalizeSalary(
        Map<String, Object> salary) {
        BigDecimal previous = null;
        for (String key : List.of("min", "target", "max")) {
            Object value = salary.remove(key);
            if (value != null) {
                BigDecimal amount = ConsultationAdviceContent.number(value, key, new BigDecimal("1000000000000000"));
                if (previous != null && previous.compareTo(amount) > 0) {
                    throw ApiException.badRequest("Salary must satisfy minimum <= negotiation target <= maximum");
                }
                previous = amount;
                salary.put(key, amount);
            }
        }
        for (String key : List.of("currency", "period", "type", "location", "basis")) {
            String value = ConsultationAdviceContent.text(salary.remove(key), key, 10000);
            if (!value.isEmpty()) {
                salary.put(key, value);
            }
        }
        choice(salary, "type", Set.of("GROSS", "NET"));
        choice(salary, "period", Set.of("MONTH", "YEAR", "HOUR"));
        if (!salary.isEmpty()) {
            salary.putIfAbsent("currency", "VND");
            salary.putIfAbsent("period", "MONTH");
            if (!salary.get("currency").toString().matches("[A-Z]{3}")) {
                throw ApiException.badRequest("Currency must be a three-letter uppercase code");
            }
        }
    }

    private static Map<String, Object> section(
        Map<String, Object> root,
        String key,
        String... keys) {
        if (root.get(key) == null) {
            root.remove(key);
            return Map.of();
        }
        Map<String, Object> value = ConsultationAdviceContent.object(root.get(key), key, Set.of(keys));
        normalizeTexts(value);
        root.put(key, value);
        return value;
    }

    private static List<Map<String, Object>> rows(
        Map<String, Object> root,
        String key,
        String... keys) {
        Object value = root.remove(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list) || list.size() > 30) {
            throw ApiException.badRequest(key + " must contain at most 30 items");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object entry : list) {
            result.add(ConsultationAdviceContent.object(entry, key, Set.of(keys)));
        }
        root.put(key, result);
        return result;
    }

    private static void normalizeTexts(
        Map<String, Object> row) {
        Map<String, Object> values = new LinkedHashMap<>(row);
        row.clear();
        values.forEach(
            (
                key,
                input) -> {
                String value = ConsultationAdviceContent.text(input, key, 10000);
                if (!value.isEmpty()) {
                    row.put(key, value);
                }
            }
        );
    }

    private static void choice(
        Map<String, Object> row,
        String key,
        Set<String> values) {
        if (row.containsKey(key) && !values.contains(row.get(key))) {
            throw ApiException.badRequest(key + " has an unsupported value");
        }
    }

    private static void required(
        Map<String, Object> row,
        String key,
        String label) {
        if (!row.containsKey(key)) {
            throw ApiException.badRequest(label + " is required");
        }
    }
}
