package com.example.intelligent_cv_matching_ai_agent.util.candidate.learning;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.util.*;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class HybridAssessmentValidator {

    private HybridAssessmentValidator() {
    }

    public static List<Map<String, Object>> validate(
        List<?> raw,
        Map<String, Object> input,
        int total,
        int foundation) {
        Checked checked = check(raw, input, total, foundation, 2, List.of());
        if (checked.direct().size() < Math.min(total, checked.allowed().size()) || checked.direct().stream()
            .filter(checked.mandatory()::contains).count() < Math.min(total, checked.mandatory().size())) {
            throw invalid("Insufficient direct coverage for the configured question budget");
        }
        validateAlternatives(input, total, checked.mandatory(), checked.direct());
        return checked.normalized();
    }

    /**
     * Validates one slice of a larger assessment. Global coverage is checked once all slices are merged, so a
     * slice only has to cover the skills planned for it and must not repeat questions from earlier slices.
     */
    public static List<Map<String, Object>> validateBatch(
        List<?> raw,
        Map<String, Object> input,
        int total,
        int foundation,
        int multipleAnswers,
        Collection<String> requiredPrimary,
        Collection<String> existingQuestionTexts) {
        Checked checked = check(raw, input, total, foundation, multipleAnswers, existingQuestionTexts);
        for (String skill : requiredPrimary) {
            if (!checked.direct().contains(skill)) {
                throw invalid("Missing PRIMARY question for planned skill " + skill);
            }
        }
        return checked.normalized();
    }

    private record Checked(
        List<Map<String, Object>> normalized,
        Set<String> direct,
        Set<String> allowed,
        Set<String> mandatory
    ) {
    }

    private static Checked check(
        List<?> raw,
        Map<String, Object> input,
        int total,
        int foundation,
        int expectedMultiple,
        Collection<String> existingQuestionTexts) {
        List<?> skills = array(input.get("assessment_skills"));
        Set<String> allowed = new HashSet<>();
        Set<String> mandatory = new HashSet<>();
        for (Object value : skills) {
            var skill = object(value);
            String name = text(skill.get("skill_name"));
            allowed.add(name);
            if (number(skill.get("priority"), 4) <= 2) {
                mandatory.add(name);
            }
        }
        if (raw.size() != total) {
            throw invalid("Incorrect question count");
        }
        String jd = text(input.get("jd_text"));
        String cv = text(object(input.get("resume")).get("text"));
        List<Map<String, Object>> normalized = new ArrayList<>();
        Set<String> direct = new HashSet<>();
        Set<String> questionTexts = new HashSet<>();
        existingQuestionTexts.forEach(existing -> questionTexts.add(SkillNames.normalize(existing)));
        int multiple = 0;
        for (Object value : raw) {
            var question = new LinkedHashMap<>(object(value));
            int part = normalized.size() < foundation ? 1 : 2;
            if (!(question.get("part") instanceof Number) || number(question.get("part"), 0) != part) {
                throw invalid("Incorrect part order");
            }
            String questionText = text(question.get("question_text"));
            String explanation = text(question.get("explanation"));
            if (!validText(questionText, 35, 300) || !validText(explanation, 25, 200)
                || !questionTexts.add(SkillNames.normalize(questionText))) {
                throw invalid("Invalid or duplicate question text");
            }
            var options = object(question.get("options"));
            if (!options.keySet().equals(Set.of("A", "B", "C", "D")) || options.values().stream().anyMatch(
                option -> !(option instanceof String label) || !validText(label, 10, 120)
            ) || options.values().stream().map(option -> SkillNames.normalize(text(option))).distinct().count() != 4) {
                throw invalid("Invalid answer options");
            }
            String correct = text(question.get("correct_option"));
            if (!correct.matches("(?=.{1,3}$)A?B?C?D?")) {
                throw invalid("Invalid answer key");
            }
            multiple += correct.length() > 1 ? 1 : 0;
            List<?> mappings = array(question.get("related_skills"));
            if (mappings.isEmpty() || mappings.size() > 1 + AssessmentEvidence.MAX_SECONDARY) {
                throw invalid("Invalid skill mapping count");
            }
            Set<String> seen = new HashSet<>();
            Map<String, Object> primary = null;
            for (Object item : mappings) {
                var mapping = object(item);
                String name = text(mapping.get("skill_name"));
                String role = text(mapping.get("evidence_role"));
                double level = number(mapping.get("assessment_level"), 0);
                String jdQuote = text(mapping.get("jd_evidence"));
                String cvQuote = text(mapping.get("cv_evidence"));
                if (!allowed.contains(name) || !seen.add(SkillNames.normalize(name))
                    || !(mapping.get("assessment_level") instanceof Number) || level != Math.floor(level)
                    || (part == 1 ? level != 1 : level < 2 || level > 4) || jdQuote.strip().length() < 8
                    || jdQuote.length() > 250 || !jd.contains(jdQuote)
                    || !(mapping.get("cv_evidence") instanceof String) || cvQuote.length() > 250
                    || (!cvQuote.isEmpty() && (cvQuote.isBlank() || !cv.contains(cvQuote)))) {
                    throw invalid("Invalid skill, calibration or literal evidence");
                }
                if ("PRIMARY".equals(role) && primary == null) {
                    primary = mapping;
                } else if (!"SECONDARY".equals(role)) {
                    throw invalid("Expected exactly one PRIMARY mapping");
                }
            }
            if (primary == null) {
                throw invalid("Missing PRIMARY skill");
            }
            String primaryName = text(primary.get("skill_name"));
            direct.add(primaryName);
            question.put("related_skill_name", primaryName);
            question.put("assessment_level", primary.get("assessment_level"));
            question.put("jd_evidence", primary.get("jd_evidence"));
            question.put("cv_evidence", primary.get("cv_evidence"));
            normalized.add(question);
        }
        if (multiple != expectedMultiple) {
            throw invalid(
                expectedMultiple == 2
                    ? "Expected exactly two multiple-answer questions"
                    : "Expected exactly " + expectedMultiple + " multiple-answer questions"
            );
        }
        return new Checked(normalized, direct, allowed, mandatory);
    }

    private static void validateAlternatives(
        Map<String, Object> input,
        int total,
        Set<String> mandatory,
        Set<String> direct) {
        List<?> requirements = array(input.get("jd_requirements"));
        var groups = requirements.stream().map(value -> object(value))
            .filter(row -> "OR".equals(row.get("relation")) && "MANDATORY".equals(row.get("importance")))
            .map(row -> array(row.get("skills")).stream().map(value -> text(value)).toList())
            .filter(group -> group.stream().noneMatch(mandatory::contains)).distinct().toList();
        if (total >= mandatory.size() + groups.size()
            && groups.stream().anyMatch(group -> group.stream().noneMatch(direct::contains))) {
            throw invalid("Missing direct evidence for a mandatory OR alternative");
        }
    }

    private static boolean validText(
        String text,
        int words,
        int characters) {
        return !text.isBlank() && text.length() <= characters && text.strip().split("\\s+").length <= words;
    }

    private static ApiException invalid(
        String reason) {
        return new InvalidAssessment(reason);
    }

    public static final class InvalidAssessment extends ApiException {

        private InvalidAssessment(
            String reason) {
            super(502, reason);
        }
    }
}
