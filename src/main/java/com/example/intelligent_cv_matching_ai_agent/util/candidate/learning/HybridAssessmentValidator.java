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
            List<String> missing = AssessmentBatchPlan.requiredPrimarySkills(input).stream()
                .filter(skill -> !checked.direct().contains(skill)).toList();
            throw invalid(
                "Insufficient direct coverage for the configured question budget; add a PRIMARY question for: "
                    + String.join(", ", missing)
            );
        }
        if (!input.containsKey("question_slots")) {
            validateAlternatives(input, total, checked.mandatory(), checked.direct());
        }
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
        if (raw.size() < total) {
            throw invalid("Return exactly " + total + " questions; only " + raw.size() + " were returned");
        }
        // Extra questions beyond the configured count are dropped instead of discarding the whole set.
        raw = raw.subList(0, total);
        String jd = text(input.get("jd_text"));
        String cv = text(object(input.get("resume")).get("text"));
        List<Map<String, Object>> normalized = new ArrayList<>();
        Set<String> direct = new HashSet<>();
        Set<String> questionTexts = new HashSet<>();
        existingQuestionTexts.forEach(existing -> questionTexts.add(SkillNames.normalize(existing)));
        int multiple = 0;
        for (Object value : raw) {
            var question = new LinkedHashMap<>(object(value));
            int number = normalized.size() + 1;
            // The position defines the section; the model's own part label is only a hint.
            int part = normalized.size() < foundation ? 1 : 2;
            question.put("part", part);
            String questionText = text(question.get("question_text"));
            String explanation = text(question.get("explanation"));
            if (!validText(questionText, 60, 300) || !validText(explanation, 50, 200)) {
                throw invalid("Question " + number + ": question_text or explanation is empty or too long");
            }
            if (!questionTexts.add(SkillNames.normalize(questionText))) {
                throw invalid("Question " + number + " repeats an earlier question");
            }
            var options = object(question.get("options"));
            if (!options.keySet().equals(Set.of("A", "B", "C", "D")) || options.values().stream()
                .anyMatch(option -> !(option instanceof String label) || !validText(label, 30, 200))) {
                throw invalid("Question " + number + ": options must be A, B, C and D, each at most 200 characters");
            }
            if (options.values().stream().map(option -> collapse(text(option)).toLowerCase(Locale.ROOT)).distinct()
                .count() != 4) {
                throw invalid("Question " + number + ": the four options must be different");
            }
            String correct = text(question.get("correct_option"));
            if (!correct.matches("(?=.{1,3}$)A?B?C?D?")) {
                throw invalid("Question " + number + ": invalid answer key");
            }
            multiple += correct.length() > 1 ? 1 : 0;
            List<?> mappings = array(question.get("related_skills"));
            if (mappings.isEmpty()) {
                throw invalid("Question " + number + ": related_skills is empty");
            }
            Set<String> seen = new HashSet<>();
            Map<String, Object> primary = null;
            List<Map<String, Object>> kept = new ArrayList<>();
            for (Object item : mappings) {
                var mapping = new LinkedHashMap<>(object(item));
                String name = text(mapping.get("skill_name"));
                boolean wantsPrimary = "PRIMARY".equals(mapping.get("evidence_role")) && primary == null;
                String where = "Question " + number + ", skill \"" + name + "\": ";
                if (!allowed.contains(name) || !seen.add(SkillNames.normalize(name))) {
                    // A bad supporting mapping is dropped; the question still stands on its PRIMARY skill.
                    if (wantsPrimary) {
                        throw invalid(where + "PRIMARY skill must be copied verbatim from assessment_skills");
                    }
                    continue;
                }
                double level = number(mapping.get("assessment_level"), part == 1 ? 1 : 2);
                int calibrated = part == 1 ? 1 : (int) Math.max(2, Math.min(4, Math.floor(level)));
                mapping.put("assessment_level", calibrated);
                String jdQuote = text(mapping.get("jd_evidence"));
                if (jdQuote.strip().length() < 8 || jdQuote.length() > 250 || !literal(jd, jdQuote)) {
                    jdQuote = jdExcerpt(jd, name, input);
                    if (jdQuote == null && !wantsPrimary) {
                        continue;
                    }
                    // The skill itself comes from the JD's extracted skill list; when the JD excerpt holds no
                    // literal wording for it, the question keeps an empty quote instead of being discarded.
                    mapping.put("jd_evidence", jdQuote == null ? "" : jdQuote);
                }
                String cvQuote = text(mapping.get("cv_evidence"));
                if (cvQuote.length() > 250 || cvQuote.isBlank() || !literal(cv, cvQuote)) {
                    // CV evidence is optional context, never a reason to discard a question.
                    mapping.put("cv_evidence", "");
                }
                if (wantsPrimary) {
                    mapping.put("evidence_role", "PRIMARY");
                    primary = mapping;
                    kept.addFirst(mapping);
                } else if (kept.size() - (primary == null ? 0 : 1) < AssessmentEvidence.MAX_SECONDARY) {
                    mapping.put("evidence_role", "SECONDARY");
                    kept.add(mapping);
                }
            }
            if (primary == null) {
                throw invalid("Question " + number + ": exactly one related_skills entry must be PRIMARY");
            }
            question.put("related_skills", kept);
            String primaryName = text(primary.get("skill_name"));
            direct.add(primaryName);
            question.put("related_skill_name", primaryName);
            question.put("assessment_level", primary.get("assessment_level"));
            question.put("jd_evidence", primary.get("jd_evidence"));
            question.put("cv_evidence", primary.get("cv_evidence"));
            normalized.add(question);
        }
        // The answer-key positions are guidance; the test page handles any mix of single and multiple answers.
        List<?> slots = array(input.get("question_slots"));
        for (int index = 0; index < slots.size(); index++) {
            var slot = object(slots.get(index));
            var question = normalized.get(index);
            if (!Objects.equals(slot.get("skill_name"), question.get("related_skill_name"))
                || number(slot.get("assessment_level"), 0) != number(question.get("assessment_level"), 0)) {
                throw invalid("Question " + (index + 1) + " must match the planned PRIMARY skill and level");
            }
        }
        if (multiple > Math.max(expectedMultiple, total / 4)) {
            throw invalid("Too many multiple-answer questions; only multiple_answer_question_numbers may have several");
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

    /** A literal JD window around the skill name, used when the model's quote was not copied exactly. */
    private static String jdExcerpt(
        String jd,
        String skill,
        Map<String, Object> input) {
        String lower = jd.toLowerCase(Locale.ROOT);
        int at = skill.isBlank() ? -1 : lower.indexOf(skill.toLowerCase(Locale.ROOT));
        if (at < 0) {
            // The extracted requirement that names this skill is the next best literal evidence.
            for (Object value : array(input.get("jd_requirements"))) {
                var requirement = object(value);
                boolean names = array(requirement.get("skills")).stream()
                    .anyMatch(item -> SkillNames.normalize(text(item)).equals(SkillNames.normalize(skill)));
                String evidence = collapse(text(requirement.get("jd_evidence")));
                evidence = evidence.substring(0, Math.min(evidence.length(), 250)).strip();
                if (names && evidence.length() >= 8 && jd.contains(evidence)) {
                    return evidence;
                }
            }
            // Otherwise anchor on the longest word of the skill name (for example "Data handling" -> "handling").
            List<String> words = Arrays.stream(skill.split("[^\\p{L}\\p{N}+#.]+")).filter(part -> part.length() >= 3)
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
            for (String word : words) {
                at = lower.indexOf(word.toLowerCase(Locale.ROOT));
                if (at >= 0) {
                    break;
                }
            }
            if (at < 0) {
                return null;
            }
        }
        int from = Math.max(0, at - 60);
        int to = Math.min(jd.length(), Math.max(at + skill.length(), from + 8) + 120);
        to = Math.min(to, from + 250);
        String excerpt = jd.substring(from, to).strip();
        return excerpt.length() < 8 || !jd.contains(excerpt) ? null : excerpt;
    }

    /** Literal quote check that ignores only differences in whitespace. */
    private static boolean literal(
        String source,
        String quote) {
        return source.contains(quote) || collapse(source).contains(collapse(quote));
    }

    private static String collapse(
        String value) {
        return value.strip().replaceAll("\\s+", " ");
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
