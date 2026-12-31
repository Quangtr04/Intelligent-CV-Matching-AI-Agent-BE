package com.example.intelligent_cv_matching_ai_agent.learning;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.learning.AssessmentService;
import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import org.springframework.transaction.PlatformTransactionManager;
import static org.mockito.Mockito.*;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentEvidence;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.HybridAssessmentValidator;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.fields;
import static org.junit.jupiter.api.Assertions.*;

class HybridAssessmentTests {

    private static final String JD = "Java programming and PostgreSQL query development required.";

    @Test
    void budgetScalesBeyondTwentyAndMaintainsPartCounts() {
        for (int count : List.of(5, 10, 20, 30)) {
            var skills = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> fields("skill_name", "Skill " + i, "priority", 2, "required_level", 3)).toList();
            var budget = AssessmentEvidence.budget(skills, 20, 8);
            assertEquals(count, budget.get("minimum_coverage_question_count"));
            assertEquals(count * 6, budget.get("deep_assessment_question_count"));
            assertEquals(
                budget.get("recommended_question_count"),
                (int) budget.get("recommended_foundation_count") + (int) budget.get("recommended_practical_count")
            );
            assertEquals(count > 20, ((List<?>) budget.get("warnings")).contains("INDEPENDENT_COVERAGE_LIMITED"));
        }
    }

    @Test
    void skillsPreserveAlternativesAndUnknownLevels() {
        var skills = AssessmentEvidence.skills(
            List.of(fields("skill_name", "Java", "is_required", true), fields("skill_name", "PostgreSQL")),
            List.of(fields("importance", "MANDATORY", "relation", "OR", "skills", List.of("PostgreSQL"))),
            null
        );
        assertEquals(2, skills.getFirst().get("priority"));
        assertEquals(true, skills.getLast().get("mandatory_alternative"));
        assertNull(skills.getLast().get("required_level"));
    }

    @Test
    void supportingAndSingleCorrectAnswerDoNotConfirmProficiency() {
        var skills = List.of(skill("Java", 2), skill("PostgreSQL", 2), skill("REST API", 2));
        var result = AssessmentEvidence.report(
            skills,
            List.of(evidence("Java", 2, true, "PRIMARY"), evidence("PostgreSQL", 2, true, "SECONDARY"))
        );
        assertEquals(100.0, result.getFirst().get("accuracy"));
        assertNull(result.getFirst().get("confirmed_level"));
        assertEquals("INSUFFICIENT_EVIDENCE", result.getFirst().get("requirement_match_status"));
        assertEquals("SUPPORTING_ONLY", result.get(1).get("evidence_status"));
        assertEquals(0, result.get(1).get("direct_question_count"));
        assertEquals("NOT_ASSESSED", result.getLast().get("evidence_status"));
        assertNull(result.getLast().get("accuracy"));
    }

    @Test
    void repeatedHighLevelEvidenceIsTentativeWithoutPrerequisiteLevels() {
        var result = AssessmentEvidence.report(
            List.of(skill("Java", 3)),
            List.of(evidence("Java", 3, true, "PRIMARY"), evidence("Java", 3, true, "PRIMARY"))
        ).getFirst();
        assertEquals(3, result.get("estimated_level"));
        assertNull(result.get("confirmed_level"));
        assertEquals("INSUFFICIENT_EVIDENCE", result.get("requirement_match_status"));
    }

    @Test
    void confirmationAndFailureUseDirectTierEvidence() {
        var rows = new ArrayList<Map<String, Object>>();
        for (int tier = 1; tier <= 3; tier++) {
            rows.add(evidence("Java", tier, tier < 3, "PRIMARY"));
            rows.add(evidence("Java", tier, tier < 3, "PRIMARY"));
        }
        rows.add(evidence("Java", 3, true, "SECONDARY"));
        var result = AssessmentEvidence.report(List.of(skill("Java", 3)), rows).getFirst();
        assertEquals(2, result.get("confirmed_level"));
        assertEquals("BELOW_REQUIREMENT", result.get("requirement_match_status"));
        assertEquals(1, result.get("supporting_correct_count"));
        assertEquals(
            "MEETS_REQUIREMENT",
            AssessmentEvidence.report(List.of(skill("Java", 2)), rows).getFirst().get("requirement_match_status")
        );
    }

    @Test
    void validatesSingleAndMultiSkillMappingsAndDerivesLegacyFields() {
        var result = validate(
            List.of(mapping("Java", 1, "PRIMARY")),
            List.of(mapping("PostgreSQL", 2, "PRIMARY"), mapping("Java", 3, "SECONDARY"))
        );
        assertEquals("PostgreSQL", result.getLast().get("related_skill_name"));
        assertEquals(2, result.getLast().get("assessment_level"));
    }

    @Test
    void rejectsUnsupportedOrMissingPrimary() {
        assertInvalid(List.of(mapping("Docker", 1, "PRIMARY")));
        assertInvalid(List.of(mapping("Java", 1, "SECONDARY")));
    }

    @Test
    void repairsFixableMappingsInsteadOfDiscardingTheWholeSet() {
        var duplicate = validate(
            List.of(mapping("Java", 1, "PRIMARY"), mapping("Java", 1, "SECONDARY"), mapping("Docker", 1, "SECONDARY")),
            List.of(mapping("PostgreSQL", 2, "PRIMARY"))
        );
        assertEquals(1, ((List<?>) duplicate.getFirst().get("related_skills")).size());

        var twoPrimary = validate(
            List.of(mapping("Java", 1, "PRIMARY"), mapping("PostgreSQL", 1, "PRIMARY")),
            List.of(mapping("PostgreSQL", 2, "PRIMARY"))
        );
        var mappings = (List<?>) twoPrimary.getFirst().get("related_skills");
        assertEquals("SECONDARY", ((Map<?, ?>) mappings.getLast()).get("evidence_role"));

        var levels = validate(List.of(mapping("Java", 2, "PRIMARY")), List.of(mapping("PostgreSQL", 1, "PRIMARY")));
        assertEquals(1, levels.getFirst().get("assessment_level"));
        assertEquals(2, levels.getLast().get("assessment_level"));

        var badQuote = mapping("Java", 1, "PRIMARY");
        badQuote.put("jd_evidence", "Fake evidence");
        badQuote.put("cv_evidence", "Not in the CV");
        var repaired = validate(List.of(badQuote), List.of(mapping("PostgreSQL", 2, "PRIMARY")));
        assertTrue(JD.contains(repaired.getFirst().get("jd_evidence").toString()));
        assertEquals("", repaired.getFirst().get("cv_evidence"));
    }

    @Test
    void validationRetriesOnceAndLeavesProviderErrorsToTheCaller() {
        var ai = mock(AiService.class);
        var service = new AssessmentService(null, null, ai, mock(PlatformTransactionManager.class));
        UUID owner = UUID.randomUUID();
        var input = fields(
            "hybrid_assessment",
            true,
            "question_count",
            2,
            "foundation_question_count",
            1,
            "jd_text",
            JD,
            "assessment_skills",
            List.of(skill("Java", 2), skill("PostgreSQL", 2))
        );
        var prepared = new AssessmentService.Prepared(
            owner,
            null,
            "Test",
            Map.of(),
            List.of(),
            List.of(JD),
            input,
            null,
            "hash",
            Map.of()
        );
        var invalid = fields("questions", List.of());
        var valid = fields(
            "questions",
            List.of(
                question(1, List.of(mapping("Java", 1, "PRIMARY"))),
                question(2, List.of(mapping("PostgreSQL", 2, "PRIMARY")))
            )
        );
        when(ai.generateForUser(eq(owner), eq("ASSESSMENT_GENERATE"), anyMap())).thenReturn(invalid, valid);
        assertEquals(valid, service.generate(prepared));
        verify(ai, times(2)).generateForUser(eq(owner), eq("ASSESSMENT_GENERATE"), anyMap());

        reset(ai);
        when(ai.generateForUser(eq(owner), eq("ASSESSMENT_GENERATE"), anyMap()))
            .thenThrow(new ApiException(504, "Provider timed out"));
        assertThrows(ApiException.class, () -> service.generate(prepared));
        verify(ai).generateForUser(eq(owner), eq("ASSESSMENT_GENERATE"), anyMap());
    }

    @Test
    void largeAssessmentsAreGeneratedInValidatedSlices() {
        var ai = mock(AiService.class);
        var service = new AssessmentService(null, null, ai, mock(PlatformTransactionManager.class));
        UUID owner = UUID.randomUUID();
        var input = fields(
            "hybrid_assessment",
            true,
            "question_count",
            50,
            "foundation_question_count",
            30,
            "jd_text",
            JD,
            "assessment_skills",
            List.of(skill("Java", 2), skill("PostgreSQL", 2))
        );
        var prepared = new AssessmentService.Prepared(
            owner,
            null,
            "Test",
            Map.of(),
            List.of(),
            List.of(JD),
            input,
            null,
            "hash",
            Map.of()
        );
        var counter = new int[]{0};
        var calls = new ArrayList<Map<String, Object>>();
        when(ai.generateForUser(eq(owner), eq("ASSESSMENT_GENERATE"), anyMap())).thenAnswer(invocation -> {
            Map<String, Object> request = invocation.getArgument(2);
            calls.add(new LinkedHashMap<>(request));
            int size = (int) request.get("question_count");
            int foundation = (int) request.get("foundation_question_count");
            var plan = (Map<?, ?>) request.get("batch_plan");
            int multiple = (int) plan.get("multiple_answer_question_count");
            var required = new ArrayList<Object>((List<?>) plan.get("required_primary_skills"));
            var questions = new ArrayList<Object>();
            for (int index = 0; index < size; index++) {
                int part = index < foundation ? 1 : 2;
                String skillName = index < required.size() ? required.get(index).toString() : "Java";
                var question = question(part, List.of(mapping(skillName, part == 1 ? 1 : 2, "PRIMARY")));
                question.put("question_text", "Which statement describes scenario number " + counter[0]++ + "?");
                question.put("correct_option", index < multiple ? "AB" : "A");
                questions.add(question);
            }
            return fields("questions", questions);
        });

        var generated = service.generate(prepared);

        assertEquals(50, ((List<?>) generated.get("questions")).size());
        assertEquals(5, calls.size());
        assertEquals(List.of(10, 10, 10, 10, 10), calls.stream().map(call -> call.get("question_count")).toList());
        assertEquals(
            List.of(10, 10, 10, 0, 0),
            calls.stream().map(call -> call.get("foundation_question_count")).toList()
        );
        assertEquals(40, ((List<?>) calls.getLast().get("existing_question_texts")).size());
    }

    @Test
    void sliceValidationRejectsQuestionsRepeatedFromEarlierSlices() {
        var repeated = question(1, List.of(mapping("Java", 1, "PRIMARY")));
        repeated.put("correct_option", "A");
        assertThrows(
            ApiException.class,
            () -> HybridAssessmentValidator.validateBatch(
                List.of(repeated),
                fields("jd_text", JD, "assessment_skills", List.of(skill("Java", 2))),
                1,
                1,
                0,
                List.of("Java"),
                List.of(repeated.get("question_text").toString())
            )
        );
    }

    @Test
    void unansweredQuestionsDoNotEstablishBelowRequirement() {
        var unanswered = evidence("Java", 1, false, "PRIMARY");
        unanswered.put("answered", false);
        var result = AssessmentEvidence
            .report(List.of(skill("Java", 1)), List.of(evidence("Java", 1, false, "PRIMARY"), unanswered)).getFirst();
        assertEquals("INSUFFICIENT_EVIDENCE", result.get("requirement_match_status"));
    }

    @Test
    void deepRoundRequiresThePlannedPrimarySkillAndLevel() {
        var questions = List.of(
            question(1, List.of(mapping("Java", 1, "PRIMARY"))),
            question(2, List.of(mapping("Java", 2, "PRIMARY")))
        );
        var input = fields(
            "jd_text",
            JD,
            "assessment_skills",
            List.of(skill("Java", 3)),
            "question_slots",
            List.of(
                fields("skill_name", "Java", "assessment_level", 1),
                fields("skill_name", "Java", "assessment_level", 2)
            )
        );
        assertEquals(2, HybridAssessmentValidator.validate(questions, input, 2, 1).size());
        questions.getLast().put("related_skills", List.of(mapping("Java", 3, "PRIMARY")));
        assertThrows(ApiException.class, () -> HybridAssessmentValidator.validate(questions, input, 2, 1));
    }

    private void assertInvalid(
        List<?> foundation) {
        assertThrows(ApiException.class, () -> validate(foundation, List.of(mapping("PostgreSQL", 2, "PRIMARY"))));
    }

    private List<Map<String, Object>> validate(
        List<?> foundation,
        List<?> practical) {
        return HybridAssessmentValidator.validate(
            List.of(question(1, foundation), question(2, practical)),
            fields("jd_text", JD, "assessment_skills", List.of(skill("Java", 2), skill("PostgreSQL", 2))),
            2,
            1
        );
    }

    private static Map<String, Object> skill(
        String name,
        int required) {
        return fields("skill_name", name, "priority", 2, "required_level", required);
    }

    private static Map<String, Object> question(
        int part,
        List<?> mappings) {
        return fields(
            "part",
            part,
            "question_text",
            "Select two properties for part " + part,
            "options",
            Map.of("A", "One", "B", "Two", "C", "Three", "D", "Four"),
            "correct_option",
            "AB",
            "explanation",
            "Properties one and two apply.",
            "related_skills",
            mappings
        );
    }

    private static Map<String, Object> mapping(
        String name,
        int level,
        String role) {
        return fields(
            "skill_name",
            name,
            "assessment_level",
            level,
            "evidence_role",
            role,
            "jd_evidence",
            JD,
            "cv_evidence",
            ""
        );
    }

    private static Map<String, Object> evidence(
        String name,
        int level,
        boolean correct,
        String role) {
        return fields("skill_name", name, "assessment_level", level, "evidence_role", role, "correct", correct);
    }
}
