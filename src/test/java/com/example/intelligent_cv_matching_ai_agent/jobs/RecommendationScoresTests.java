package com.example.intelligent_cv_matching_ai_agent.jobs;

import com.example.intelligent_cv_matching_ai_agent.util.candidate.jobs.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;
import static org.junit.jupiter.api.Assertions.*;

class RecommendationScoresTests {

    private CandidateSearchProfile.Document candidate(
        String title,
        Set<String> skills) {
        return new CandidateSearchProfile.Document(
            List.of(),
            fields("desired_job_title", title),
            "",
            "",
            new QuickJobMatcher.Evidence(skills, "", null, false),
            Map.of()
        );
    }

    @Test
    void prioritizesRequiredSkillsAndSupportsConfiguredWeights() {
        var job = fields(
            "job_title",
            "Frontend Developer",
            "skills",
            List.of(
                fields("name", "React.js", "required", false),
                fields("name", "React", "required", true),
                fields("name", "Docker", "required", false)
            )
        );
        RecommendationScores.apply(job, candidate("Frontend Dev", Set.of("React")));
        assertEquals(0.73, number(job.get("final_score"), -1), 0.000001);
        assertEquals(1, job.get("priority_skill_total"));
        assertEquals(1, job.get("non_priority_skill_total"));
        RecommendationScores.apply(job, candidate("Frontend Dev", Set.of("Docker")));
        assertEquals(0.37, number(job.get("final_score"), -1), 0.000001);
        RecommendationScores
            .apply(job, candidate("Frontend Dev", Set.of("React")), new RecommendationScores.Weights(80, 20, 60, 40));
        assertEquals(0.68, number(job.get("final_score"), -1), 0.000001);
        assertThrows(IllegalArgumentException.class, () -> new RecommendationScores.Weights(90, 20, 70, 30));
    }

    @Test
    void skillCoverageAndPositionDetermineScoreAndOrderBeforeTakingTopResults() {
        var candidate = candidate("Frontend Dev", Set.of("React", "Docker"));
        var lower = fields(
            "id",
            "a",
            "job_title",
            "Frontend Developer",
            "vector_score",
            0.95,
            "skills",
            List.of(fields("name", "Python"))
        );
        var higher = fields(
            "id",
            "b",
            "job_title",
            "Senior Front-end Developer",
            "vector_score",
            0.4,
            "skills",
            List.of(
                fields("name", "React"),
                fields("name", "React.js"),
                fields("name", "Docker"),
                fields("name", "Java"),
                fields("name", "SQL")
            )
        );
        var jobs = new ArrayList<>(List.of(lower, higher));
        jobs.forEach(job -> RecommendationScores.apply(job, candidate));
        jobs.sort(RecommendationScores.ranking());
        assertSame(higher, jobs.getFirst());
        var assessment = RecommendationScores.assessment(higher);
        assertEquals(0.55, number(assessment.get("score"), -1), 0.000001);
        assertEquals(0.1, number(lower.get("final_score"), -1), 0.000001);
        assertEquals(0.90, assessment.get("skill_weight"));
        assertEquals(0.10, assessment.get("position_weight"));
        assertEquals(2, assessment.get("skill_match_count"));
        assertEquals(4, assessment.get("skill_total"));
        assertEquals(1.0, assessment.get("position_similarity"));
        assertEquals(RecommendationScores.KIND, assessment.get("score_kind"));
    }

    @Test
    void missingInputsDoNotRedistributeWeightsOrTreatVectorScoreAsSuitability() {
        var titleOnly = fields("job_title", "Backend Developer");
        RecommendationScores.apply(titleOnly, candidate("Backend Developer", Set.of()));
        assertEquals(0.10, titleOnly.get("final_score"));
        var skillOnly = fields("job_title", "Backend Developer", "skills", List.of(fields("name", "Java")));
        RecommendationScores.apply(skillOnly, candidate("", Set.of("Java")));
        assertEquals(0.90, skillOnly.get("final_score"));
        assertNull(RecommendationScores.assessment(skillOnly).get("position_similarity"));
        var noEvidence = fields("vector_score", 0.9);
        RecommendationScores.apply(noEvidence, candidate("", Set.of()));
        assertFalse(RecommendationScores.hasScore(noEvidence));
        assertNull(noEvidence.get("final_score"));
    }

    @Test
    void quoteValidationAllowsWhitespaceFormattingButRejectsFabricatedOrBlankQuotes() {
        UUID id = UUID.randomUUID();
        var batch = List.of(fields("id", id, "jd_evidence", "Experience with Java\nand APIs"));
        var answer = fields(
            "job_id",
            id,
            "score",
            0.75,
            "assessment_status",
            "SUFFICIENT_EVIDENCE",
            "evidence",
            List.of(fields("cv_quote", "Built Java APIs", "jd_quote", "Java and APIs"))
        );
        var result =
            JobMatchRerank.validateRecommendations(batch, fields("results", List.of(answer)), "Built Java\nAPIs");
        assertEquals(true, result.get(id).get("usable"));
        assertEquals("SCORED", result.get(id).get("validation_status"));
        answer.put("evidence", List.of(fields("cv_quote", "Built AWS systems", "jd_quote", "Java and APIs")));
        assertEquals(
            "INVALID_EVIDENCE",
            JobMatchRerank.validateRecommendations(batch, fields("results", List.of(answer)), "Built Java APIs").get(id)
                .get("validation_status")
        );
        answer.put("evidence", List.of(fields("cv_quote", "\u00a0", "jd_quote", "Java and APIs")));
        assertEquals(
            false,
            JobMatchRerank.validateRecommendations(batch, fields("results", List.of(answer)), "Built Java APIs").get(id)
                .get("usable")
        );
    }

    @Test
    void recommendationPayloadOmitsRepeatedCatalogAndRuleSnapshotsButKeepsGroundedRequirements() {
        var source = fields(
            "id",
            UUID.randomUUID(),
            "job_title",
            "Java backend",
            "parsed_requirements",
            "Java required",
            "raw_content",
            "Requirements: Java required",
            "skills",
            List.of(fields("name", "Java", "required", true)),
            "rule_assessment",
            fields(
                "requirement_coverage",
                0.5,
                "experience_status",
                "UNVERIFIED",
                "bloom_requirements",
                "catalog-data".repeat(20000),
                "requirements",
                "catalog-data".repeat(20000)
            )
        );
        var batch = JobMatchRerank.recommendationBatches(List.of(source)).getFirst();
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(batch);
        assertTrue(json.length() < 15000);
        assertFalse(json.contains("catalog-data"));
        assertTrue(text(batch.getFirst().get("jd_evidence")).contains("Java required"));
        assertEquals(0.5, object(batch.getFirst().get("rule_assessment")).get("requirement_coverage"));
        assertFalse(object(batch.getFirst().get("rule_assessment")).containsKey("bloom_requirements"));
    }
}
