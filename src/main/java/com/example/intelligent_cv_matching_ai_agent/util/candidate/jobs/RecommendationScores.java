package com.example.intelligent_cv_matching_ai_agent.util.candidate.jobs;

import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import java.util.regex.Pattern;
import java.util.*;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

/** Scores job recommendations from skill coverage and title similarity. */
public final class RecommendationScores {

    public static final String KIND = "RECOMMENDATION_SKILLS_POSITION";

    public static final Weights DEFAULT_WEIGHTS = new Weights(90, 10, 70, 30);

    private static final Pattern SENIORITY =
        Pattern.compile("intern|fresher|junior|middle|mid|senior|sr|jr|principal|staff|level|\\d+");

    public record SkillComparison(
        List<String> matched,
        List<String> missing,
        int priorityMatched,
        int priorityTotal
    ) {
    }

    public record Weights(
        int skillPercent,
        int positionPercent,
        int prioritySkillPercent,
        int nonPrioritySkillPercent
    ) {

        public Weights {
            if (skillPercent < 0 || skillPercent > 100 || positionPercent != 100 - skillPercent
                || prioritySkillPercent < 0 || prioritySkillPercent > 100
                || nonPrioritySkillPercent != 100 - prioritySkillPercent) {
                throw new IllegalArgumentException("Recommendation weight pairs must each total 100 percent");
            }
        }
    }

    private record JobSkill(
        String name,
        boolean priority
    ) {
    }

    private RecommendationScores() {
    }

    public static void apply(
        Map<String, Object> job,
        CandidateSearchProfile.Document candidate) {
        apply(job, candidate, DEFAULT_WEIGHTS);
    }

    public static void apply(
        Map<String, Object> job,
        CandidateSearchProfile.Document candidate,
        Weights weights) {
        var skills = compareSkills(job, candidate);
        int matched = skills.matched().size();
        int total = matched + skills.missing().size();
        int priorityMatched = skills.priorityMatched();
        int priorityTotal = skills.priorityTotal();
        int nonPriorityMatched = matched - priorityMatched;
        int nonPriorityTotal = total - priorityTotal;
        Double priorityCoverage = priorityTotal == 0 ? null : (double) priorityMatched / priorityTotal;
        Double nonPriorityCoverage = nonPriorityTotal == 0 ? null : (double) nonPriorityMatched / nonPriorityTotal;
        Double position =
            positionSimilarity(text(candidate.profile().get("desired_job_title")), text(job.get("job_title")));
        boolean available = total > 0 || position != null;
        // With only one skill group, that group supplies the whole skill component.
        double coverage = priorityCoverage == null
            ? Objects.requireNonNullElse(nonPriorityCoverage, 0.0)
            : nonPriorityCoverage == null
                ? priorityCoverage
                : (weights.prioritySkillPercent() * priorityCoverage
                    + weights.nonPrioritySkillPercent() * nonPriorityCoverage) / 100;
        double score =
            (weights.skillPercent() * coverage + weights.positionPercent() * Objects.requireNonNullElse(position, 0.0))
                / 100;
        job.put("score_available", available);
        job.put("final_score", available ? score : null);
        job.put("skill_coverage", total > 0 ? coverage : null);
        job.put("skill_match_count", matched);
        job.put("skill_total", total);
        job.put("skill_weight", weights.skillPercent() / 100.0);
        job.put("position_weight", weights.positionPercent() / 100.0);
        job.put("priority_skill_weight", weights.prioritySkillPercent() / 100.0);
        job.put("non_priority_skill_weight", weights.nonPrioritySkillPercent() / 100.0);
        job.put("priority_skill_match_count", priorityMatched);
        job.put("priority_skill_total", priorityTotal);
        job.put("non_priority_skill_match_count", nonPriorityMatched);
        job.put("non_priority_skill_total", nonPriorityTotal);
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
            job.get("skill_weight"),
            "position_weight",
            job.get("position_weight"),
            "priority_skill_weight",
            job.get("priority_skill_weight"),
            "non_priority_skill_weight",
            job.get("non_priority_skill_weight"),
            "priority_skill_match_count",
            job.get("priority_skill_match_count"),
            "priority_skill_total",
            job.get("priority_skill_total"),
            "non_priority_skill_match_count",
            job.get("non_priority_skill_match_count"),
            "non_priority_skill_total",
            job.get("non_priority_skill_total"),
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
        Map<String, JobSkill> jobSkills = new LinkedHashMap<>();
        for (Object entry : array(job.get("skills"))) {
            var row = object(entry);
            String name = text(row.get("name"));
            if (!name.isBlank()) {
                boolean priority = Boolean.TRUE.equals(row.get("required"));
                var skill = new JobSkill(catalog.canonicalName(name), priority);
                jobSkills.merge(
                    catalog.comparisonKey(name),
                    skill,
                    (
                        first,
                        next) -> next.priority() ? next : first
                );
            }
        }
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        int priorityMatched = 0;
        int priorityTotal = 0;
        for (var entry : jobSkills.entrySet()) {
            var skill = entry.getValue();
            boolean matches = candidateSkills.contains(entry.getKey());
            (matches ? matched : missing).add(skill.name());
            if (skill.priority()) {
                priorityTotal++;
                if (matches) {
                    priorityMatched++;
                }
            }
        }
        return new SkillComparison(matched, missing, priorityMatched, priorityTotal);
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
