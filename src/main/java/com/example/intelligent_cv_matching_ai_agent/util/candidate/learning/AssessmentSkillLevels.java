package com.example.intelligent_cv_matching_ai_agent.util.candidate.learning;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class AssessmentSkillLevels {

    private static final List<String> LEVELS = List.of("", "BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT");

    private AssessmentSkillLevels() {
    }

    public static int rank(
        String name) {
        return Math.max(0, LEVELS.indexOf(name.strip().toUpperCase(java.util.Locale.ROOT)));
    }

    public static String level(
        int rank) {
        return LEVELS.get(rank);
    }

    /** A level needs at least two questions and 70% correct, with each lower level passed. */
    public static Map<String, Integer> measure(
        List<Map<String, Object>> questions,
        List<?> calibration) {
        Map<String, int[][]> counts = new LinkedHashMap<>();
        for (var question : questions) {
            String key = SkillNames.normalize(text(question.get("related_skill_name")));
            if (key.isBlank() || "general".equals(key)) {
                continue;
            }
            int index = (int) number(question.get("sequence_order"), 0) - 1;
            int part = (int) number(question.get("part"), 0);
            int level = part == 1
                ? 1
                : part == 2 && index >= 0 && index < calibration.size() ? (int) number(calibration.get(index), 0) : 0;
            if (level < 1 || level > 4 || (part == 2 && level < 2)) {
                continue;
            }
            int[] tier = counts.computeIfAbsent(key, ignored -> new int[5][2])[level];
            tier[0]++;
            if (Boolean.TRUE.equals(question.get("correct"))) {
                tier[1]++;
            }
        }
        Map<String, Integer> levels = new LinkedHashMap<>();
        counts.forEach(
            (
                key,
                tiers) -> {
                if (tiers[1][0] < AssessmentEvidence.MIN_DIRECT) {
                    return;
                }
                int achieved = 0;
                for (int level = 1; level <= 4; level++) {
                    if (tiers[level][0] < AssessmentEvidence.MIN_DIRECT
                        || tiers[level][1] * 100 < AssessmentEvidence.PASS_PERCENT * tiers[level][0]) {
                        break;
                    }
                    achieved = level;
                }
                levels.put(key, achieved);
            }
        );
        return levels;
    }
}
