package com.example.intelligent_cv_matching_ai_agent.util.candidate.jobs;

import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import java.util.regex.Pattern;
import java.util.*;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

/** Scores job recommendations from skill coverage and title similarity. */
public final class RecommendationScores {

    public static final String KIND = "RECOMMENDATION_SKILLS_POSITION";

    private static final double SKILL_WEIGHT = 0.90;

    private static final double POSITION_WEIGHT = 0.10;

    private static final Pattern SENIORITY =
        Pattern.compile("intern|fresher|junior|middle|mid|senior|sr|jr|principal|staff|level|\\d+");

    public record SkillComparison(
        List<String> matched,
        List<String> missing
    ) {
    }

    private RecommendationScores() {
    }

    public static void apply(
        Map<String, Object> job,
        CandidateSearchProfile.Document candidate) {
        var skills = compareSkills(job, candidate);
        int matched = skills.matched().size();
        int total = matched + skills.missing().size();
        Double position =
            positionSimilarity(text(candidate.profile().get("desired_job_title")), text(job.get("job_title")));
        boolean available = total > 0 || position != null;
        double coverage = total == 0 ? 0 : (double) matched / total;
        double score = SKILL_WEIGHT * coverage + POSITION_WEIGHT * (position == null ? 0 : position);
        job.put("score_available", available);
        job.put("final_score", available ? score : null);
        job.put("skill_coverage", total > 0 ? coverage : null);
        job.put("skill_match_count", matched);
        job.put("skill_total", total);
        job.put("position_similarity", position);
    }

    private static Double positionSimilarity(
        String candidateTitle,
        String jobTitle) {
        var candidate = positionTokens(candidateTitle);
        var target = positionTokens(jobTitle);
        if (candidate.isEmpty() || target.isEmpty()) {
            return null;
        }
        long shared = candidate.stream().filter(target::contains).count();
        return 2.0 * shared / (candidate.size() + target.size());
    }

    private static Set<String> positionTokens(
        String title) {
        String normalized = SkillCatalog.fold(title).replaceAll("\\b(front|back|full)[\\s-]+(end|stack)\\b", "$1$2")
            .replaceAll("\\b(?:lap trinh vien|dev)\\b", "developer");
        Set<String> tokens = new HashSet<>();
        for (String token : normalized.split("[^a-z0-9+#.]+")) {
            token = token.replaceAll("^\\.+|\\.+$", "");
            if (!token.isBlank() && !SENIORITY.matcher(token).matches()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    public static Map<String, Object> assessment(
        Map<String, Object> job) {
        return fields(
            "score",
            job.get("final_score"),
            "score_kind",
            KIND,
            "skill_weight",
            SKILL_WEIGHT,
            "position_weight",
            POSITION_WEIGHT,
            "skill_coverage",
            job.get("skill_coverage"),
            "skill_match_count",
            job.get("skill_match_count"),
            "skill_total",
            job.get("skill_total"),
            "position_similarity",
            job.get("position_similarity"),
            "suitability_score_available",
            job.get("score_available")
        );
    }

    public static SkillComparison compareSkills(
        Map<String, Object> job,
        CandidateSearchProfile.Document candidate) {
        SkillCatalog catalog = SkillCatalog.get();
        Set<String> candidateSkills = new HashSet<>();
        candidate.evidence().skills().forEach(skill -> candidateSkills.add(catalog.comparisonKey(text(skill))));
        Map<String, String> jobSkills = new LinkedHashMap<>();
        for (Object entry : array(job.get("skills"))) {
            String name = text(object(entry).get("name"));
            if (!name.isBlank()) {
                jobSkills.putIfAbsent(catalog.comparisonKey(name), catalog.canonicalName(name));
            }
        }
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        jobSkills.forEach(
            (
                key,
                name) -> (candidateSkills.contains(key) ? matched : missing).add(name)
        );
        return new SkillComparison(matched, missing);
    }

    public static Comparator<Map<String, Object>> ranking() {
        return Comparator.<Map<String, Object>>comparingDouble(job -> number(job.get("final_score"), -1)).reversed()
            .thenComparing(job -> text(job.get("id")));
    }

    public static boolean hasScore(
        Map<String, Object> job) {
        double score = number(job.get("final_score"), -1);
        return Double.isFinite(score) && score >= 0 && score <= 1;
    }
}
