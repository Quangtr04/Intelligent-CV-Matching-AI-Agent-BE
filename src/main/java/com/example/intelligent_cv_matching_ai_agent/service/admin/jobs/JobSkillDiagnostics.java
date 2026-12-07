package com.example.intelligent_cv_matching_ai_agent.service.admin.jobs;

import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.JobRequirementExtractor;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.JobSkillProficiency;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillRubric;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jsoup.Jsoup;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class JobSkillDiagnostics {

    private JobSkillDiagnostics() {
    }

    public static Map<String, Object> forJob(
        Map<String, Object> job) {
        var extraction = JobRequirementExtractor.forJob(job);
        var candidates = JobSkillProficiency.candidates(job);
        var issues = new LinkedHashMap<String, Map<String, Object>>();
        var source = JobRequirementExtractor.fromSource(job);
        for (var clause : source.requirements()) {
            if (SkillCatalog.fold(clause.text()).matches(".*(?:must not|khong duoc).*"))
                continue;
            for (var skill : clause.skills()) {
                if (!candidates.containsKey(skill.id()))
                    add(issues, "EXTRACTION_OMITTED", skill.id(), skill.name(), clause.text(), null);
            }
            if (!"RESPONSIBILITY".equals(clause.importance())) {
                for (String fragment : clause.text().split("(?iu),|\\b(?:and|or|v\u00e0|ho\u1eb7c)\\b")) {
                    String name = fragment.strip()
                        .replaceFirst(
                            "(?iu)^(?:skills?\\s*:|experience (?:with|in)|knowledge of|familiarity with|"
                                + "kinh nghi\u1ec7m (?:v\u1edbi|v\u1ec1)|ki\u1ebfn th\u1ee9c v\u1ec1)\\s*",
                            ""
                        ).strip().replaceFirst("[.!?]+$", "").strip();
                    if (name.matches("[\\p{L}][\\p{L}\\d+#./-]*(?: [\\p{L}\\d+#./-]+){0,2}")
                        && !SkillCatalog.fold(name).matches(
                            ".*\\b(?:degree|years?|experience|required|preferred|"
                                + "bang cap|nam|kinh nghiem|yeu cau|must|ability)\\b.*"
                        ) && JobRequirementExtractor.recognize(fragment).isEmpty()) {
                        add(issues, "POSSIBLE_UNKNOWN_SKILL", null, name, clause.text(), null);
                    }
                }
                if (clause.skills().isEmpty())
                    add(issues, "REVIEW_CLAUSE", null, null, clause.text(), null);
            }
        }
        var rubric = SkillRubric.get();
        for (var candidate : candidates.values()) {
            var skill = candidate.skill();
            if (!rubric.skillRubrics().containsKey(skill.id()))
                add(
                    issues,
                    "RUBRIC_FALLBACK",
                    skill.id(),
                    skill.name(),
                    candidate.clauses().getFirst().get("text"),
                    candidate.rubric().name()
                );
        }
        Object analysis = SkillRubric.currentAnalysis(job);
        var results = "COMPLETED".equals(job.get("skill_proficiency_status"))
            ? array(object(analysis).get("results"))
            : List.of();
        var returned = new java.util.HashSet<String>();
        for (Object value : results) {
            var row = object(value);
            String status = text(row.get("status"));
            returned.add(text(row.get("skill_id")));
            if ("NOT_ASSESSED".equals(status) || "INSUFFICIENT_EVIDENCE".equals(status)) {
                String code = "NOT_ASSESSED".equals(status) ? "AI_OMITTED" : status;
                String id = text(row.get("skill_id"));
                var candidate = candidates.get(id);
                Object evidence = candidate == null ? row.get("evidence") : candidate.clauses().getFirst().get("text");
                add(issues, code, id, text(row.get("skill_name")), evidence, row.get("reason"));
            }
        }
        if (analysis != null && "COMPLETED".equals(job.get("skill_proficiency_status"))) {
            for (var candidate : candidates.values()) {
                var skill = candidate.skill();
                if (!returned.contains(skill.id()))
                    add(
                        issues,
                        "AI_OMITTED",
                        skill.id(),
                        skill.name(),
                        candidate.clauses().getFirst().get("text"),
                        null
                    );
            }
        }
        for (Object value : array(job.get("skill_proficiency_diagnostics"))) {
            var row = object(value);
            add(
                issues,
                text(row.get("code")),
                (String) row.get("skillId"),
                (String) row.get("skillName"),
                row.get("evidence"),
                row.get("detail")
            );
        }
        String content = text(job.get("original_content"));
        if (content.isBlank())
            content = text(job.get("raw_content"));
        String jd = Jsoup.parse(content.substring(0, Math.min(content.length(), 100_000))).wholeText().strip();
        return fields(
            "issues",
            List.copyOf(issues.values()),
            "jd",
            jd,
            "extractionStatus",
            extraction.status(),
            "verified",
            Boolean.TRUE.equals(job.get("requirement_extraction_verified")),
            "stale",
            analysis == null && job.get("skill_proficiency_analysis") != null
        );
    }

    private static void add(
        Map<String, Map<String, Object>> issues,
        String code,
        String id,
        String name,
        Object evidence,
        Object detail) {
        String key = code + ":" + (id != null ? id : name != null ? name : evidence);
        issues.putIfAbsent(
            key,
            fields("code", code, "skillId", id, "skillName", name, "evidence", evidence, "detail", detail)
        );
    }
}
