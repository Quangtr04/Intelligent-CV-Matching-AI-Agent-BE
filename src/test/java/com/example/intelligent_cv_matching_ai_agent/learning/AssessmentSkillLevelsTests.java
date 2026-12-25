package com.example.intelligent_cv_matching_ai_agent.learning;

import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentSkillLevels;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AssessmentSkillLevelsTests {

    @Test
    void needsRepeatedEvidenceAtEveryEarlierLevel() {
        var questions = List.of(
            question(1, 1, "React", true),
            question(2, 1, "React.js", true),
            question(3, 2, "React", true),
            question(4, 2, "React", true),
            question(5, 2, "React", true),
            question(6, 2, "React", true)
        );
        assertEquals(Map.of("react", 2), AssessmentSkillLevels.measure(questions, List.of(1, 1, 2, 2, 4, 4)));
        assertEquals(Map.of("react", 1), AssessmentSkillLevels.measure(questions, List.of()));
    }

    @Test
    void excludesGeneralAndSparseQuestionsAndReportsAnUnpassedFoundationAsL0() {
        var questions = List.of(
            question(1, 1, "General", true),
            question(2, 1, "General", true),
            question(3, 1, "Java", true),
            question(4, 1, "Docker", true),
            question(5, 1, "Docker", false)
        );
        assertEquals(Map.of("docker", 0), AssessmentSkillLevels.measure(questions, List.of()));
    }

    private static Map<String, Object> question(
        int order,
        int part,
        String name,
        boolean correct) {
        return Map.of("sequence_order", order, "part", part, "related_skill_name", name, "correct", correct);
    }
}
