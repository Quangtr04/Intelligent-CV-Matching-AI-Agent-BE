package com.example.intelligent_cv_matching_ai_agent.util.candidate.learning;

import java.util.*;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class AssessmentEvidence {

    public static final int MIN_DIRECT = 2;

    public static final int PASS_PERCENT = 70;

    public static final int MAX_SECONDARY = 2;

    private AssessmentEvidence() {
    }

    public static List<Map<String, Object>> skills(
        List<Map<String, Object>> skills,
        List<Map<String, Object>> requirements,
        Object analysis) {
        Map<String, Integer> levels = new HashMap<>();
        for (Object raw : array(object(analysis).get("results"))) {
            var row = object(raw);
            int level = (int) number(row.get("required_level"), 0);
            if (level >= 1 && level <= 4) {
                levels.put(SkillNames.normalize(text(row.get("skill_name"))), level);
            }
        }
        return skills.stream().map(skill -> {
            String name = text(skill.get("skill_name"));
            String key = SkillNames.normalize(name);
            Set<String> importance = new HashSet<>();
            boolean alternative = false;
            for (var requirement : requirements) {
                if (array(requirement.get("skills")).stream()
                    .noneMatch(item -> SkillNames.normalize(text(item)).equals(key))) {
                    continue;
                }
                String kind = text(requirement.get("importance"));
                if ("OR".equals(requirement.get("relation")) && "MANDATORY".equals(kind)) {
                    alternative = true;
                } else {
                    importance.add(kind);
                }
            }
            boolean mandatory = Boolean.TRUE.equals(skill.get("is_required")) || importance.contains("MANDATORY");
            int priority =
                mandatory ? (importance.contains("RESPONSIBILITY") ? 1 : 2) : importance.contains("PREFERRED") ? 3 : 4;
            return fields(
                "skill_name",
                name,
                "skill_id",
                skill.get("skill_id"),
                "required_level",
                levels.get(key),
                "priority",
                priority,
                "mandatory_alternative",
                alternative && !mandatory
            );
        }).sorted(Comparator.comparingInt(skill -> (int) number(skill.get("priority"), 4))).toList();
    }

    public static Map<String, Object> budget(
        List<Map<String, Object>> skills,
        int configured,
        int foundation) {
        int standard = 0;
        int deep = 0;
        int recommendedFoundation = 0;
        int deepFoundation = 0;
        int mandatory = 0;
        int preferred = 0;
        for (var skill : skills) {
            int priority = (int) number(skill.get("priority"), 4);
            int target = (int) number(skill.get("required_level"), 2);
            int questions = 5 - priority;
            standard += questions;
            int depth = Math.max(questions, MIN_DIRECT * target);
            deep += depth;
            deepFoundation += target == 1 ? depth : MIN_DIRECT;
            recommendedFoundation += target == 1 || questions <= MIN_DIRECT ? questions : MIN_DIRECT;
            mandatory += priority <= 2 ? 1 : 0;
            preferred += priority == 3 ? 1 : 0;
        }
        int recommended = Math.max(2, standard);
        int recommendedPartOne = Math.max(1, Math.min(recommended - 1, recommendedFoundation));
        List<String> warnings = new ArrayList<>();
        if (configured < skills.size()) {
            warnings.add("INDEPENDENT_COVERAGE_LIMITED");
        }
        if (configured < deep) {
            warnings.add("PROFICIENCY_EVIDENCE_LIMITED");
        }
        if (foundation < recommendedPartOne || configured - foundation < recommended - recommendedPartOne) {
            warnings.add("PART_BUDGET_LIMITED");
        }
        return fields(
            "total_skills",
            skills.size(),
            "mandatory_skills",
            mandatory,
            "preferred_skills",
            preferred,
            "eligible_skills",
            skills.size(),
            "minimum_coverage_question_count",
            skills.size(),
            "recommended_question_count",
            recommended,
            "recommended_foundation_count",
            recommendedPartOne,
            "recommended_practical_count",
            recommended - recommendedPartOne,
            "deep_assessment_question_count",
            Math.max(2, deep),
            "deep_foundation_count",
            Math.max(1, Math.min(Math.max(2, deep) - 1, deepFoundation)),
            "configured_question_count",
            configured,
            "configured_foundation_count",
            foundation,
            "configured_practical_count",
            configured - foundation,
            "budget_status",
            warnings.isEmpty() ? "SUFFICIENT" : "LIMITED",
            "warnings",
            warnings
        );
    }

    public static Map<String, Object> coverage(
        List<?> skills,
        List<Map<String, Object>> evidence) {
        Set<String> direct = new HashSet<>();
        Set<String> supporting = new HashSet<>();
        for (var row : evidence) {
            String name = SkillNames.normalize(text(row.get("skill_name")));
            ("PRIMARY".equals(row.get("evidence_role")) ? direct : supporting).add(name);
        }
        supporting.removeAll(direct);
        int mandatory = 0;
        int coveredMandatory = 0;
        for (Object item : skills) {
            var skill = object(item);
            if (number(skill.get("priority"), Boolean.TRUE.equals(skill.get("is_required")) ? 2 : 4) <= 2) {
                mandatory++;
                if (direct.contains(SkillNames.normalize(text(skill.get("skill_name"))))) {
                    coveredMandatory++;
                }
            }
        }
        int covered = direct.size() + supporting.size();
        return fields(
            "total_skills",
            skills.size(),
            "eligible_skills",
            skills.size(),
            "covered_skills",
            covered,
            "directly_covered_skills",
            direct.size(),
            "supporting_only_skills",
            supporting.size(),
            "unassessed_skills",
            Math.max(0, skills.size() - covered),
            "mandatory_skills",
            mandatory,
            "directly_covered_mandatory_skills",
            coveredMandatory
        );
    }

    public static List<Map<String, Object>> report(
        List<?> skills,
        List<Map<String, Object>> evidence) {
        Map<String, List<Map<String, Object>>> bySkill = new HashMap<>();
        for (var row : evidence) {
            bySkill.computeIfAbsent(SkillNames.normalize(text(row.get("skill_name"))), ignored -> new ArrayList<>())
                .add(row);
        }
        return skills.stream().map(raw -> {
            var skill = object(raw);
            var rows = bySkill.getOrDefault(SkillNames.normalize(text(skill.get("skill_name"))), List.of());
            return result(skill, rows);
        }).toList();
    }

    private static Map<String, Object> result(
        Map<String, Object> skill,
        List<Map<String, Object>> rows) {
        int[][] tiers = new int[5][2];
        int direct = 0, correct = 0, supporting = 0, supportingCorrect = 0;
        for (var row : rows) {
            int right = Boolean.TRUE.equals(row.get("correct")) ? 1 : 0;
            if ("SECONDARY".equals(row.get("evidence_role"))) {
                supporting++;
                supportingCorrect += right;
                continue;
            }
            direct++;
            correct += right;
            int level = (int) number(row.get("assessment_level"), 0);
            if (level >= 1 && level <= 4 && !Boolean.FALSE.equals(row.get("answered"))) {
                tiers[level][0]++;
                tiers[level][1] += right;
            }
        }
        Integer estimated = null;
        Integer confirmed = null;
        boolean contiguous = true;
        boolean lowerFailed = false;
        for (int level = 1; level <= 4; level++) {
            boolean passed = tiers[level][0] >= MIN_DIRECT && tiers[level][1] * 100 >= PASS_PERCENT * tiers[level][0];
            contiguous &= passed;
            if (passed) {
                if (!lowerFailed) {
                    estimated = level;
                }
                if (contiguous) {
                    confirmed = level;
                    estimated = level;
                }
            }
            lowerFailed |= tiers[level][0] >= MIN_DIRECT && !passed;
        }
        int target = (int) number(skill.get("required_level"), 0);
        boolean targetTested = target > 0 && tiers[target][0] >= MIN_DIRECT;
        boolean targetFailed = targetTested && tiers[target][1] * 100 < PASS_PERCENT * tiers[target][0];
        boolean higherPassed = false;
        for (int level = target + 1; level <= 4; level++) {
            higherPassed |= tiers[level][0] >= MIN_DIRECT && tiers[level][1] * 100 >= PASS_PERCENT * tiers[level][0];
        }
        String status = direct == 0
            ? (supporting == 0 ? "NOT_ASSESSED" : "SUPPORTING_ONLY")
            : confirmed != null || (targetFailed && !higherPassed)
                ? "SUFFICIENT_EVIDENCE"
                : estimated != null ? "LIMITED_EVIDENCE" : "INSUFFICIENT_EVIDENCE";
        String match = rows.isEmpty()
            ? "NOT_ASSESSED"
            : target == 0
                ? "REQUIREMENT_UNKNOWN"
                : confirmed != null && confirmed >= target
                    ? (confirmed > target ? "EXCEEDS_REQUIREMENT" : "MEETS_REQUIREMENT")
                    : targetFailed && !higherPassed ? "BELOW_REQUIREMENT" : "INSUFFICIENT_EVIDENCE";
        return fields(
            "skill_name",
            skill.get("skill_name"),
            "skill_id",
            skill.get("skill_id"),
            "required_level",
            skill.get("required_level"),
            "estimated_level",
            estimated,
            "confirmed_level",
            confirmed,
            "direct_question_count",
            direct,
            "direct_correct_count",
            correct,
            "supporting_question_count",
            supporting,
            "supporting_correct_count",
            supportingCorrect,
            "accuracy",
            direct == 0 ? null : 100.0 * correct / direct,
            "evidence_status",
            status,
            "requirement_match_status",
            match,
            "mandatory_alternative",
            skill.get("mandatory_alternative"),
            "questions_per_level",
            List.of(tiers[1][0], tiers[2][0], tiers[3][0], tiers[4][0])
        );
    }
}
