package com.example.intelligent_cv_matching_ai_agent.service.candidate.learning;

import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;

import com.example.intelligent_cv_matching_ai_agent.repository.candidate.learning.AssessmentRepository;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;

import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.AssessmentQuestionCount;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentValidator;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentEvidence;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.HybridAssessmentValidator;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentBatchPlan;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentSkillLevels;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeInput;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.SkillNames;
import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.learning.AssessmentRequest;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.LearningInputContext;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeContent;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.JobPostingParser;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.JobRequirementExtractor;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

@Service
public class AssessmentService {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AssessmentService.class);

    private static final int SECONDS_PER_QUESTION = 90;

    private final AssessmentRepository db;

    private final CurrentUser user;

    private final AiService ai;

    private final TransactionTemplate transactions;

    private final JsonMapper mapper = JsonMapper.builder().build();

    public AssessmentService(
        AssessmentRepository db,
        CurrentUser user,
        AiService ai,
        PlatformTransactionManager transactionManager) {
        this.db = db;
        this.user = user;
        this.ai = ai;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public Map<String, Object> get(
        UUID id) {
        return getForOwner(id, user.id());
    }

    public Map<String, Object> getForOwner(
        UUID id,
        UUID owner) {
        var session = db.getAssessmentSessionsById(id, owner);
        Instant deadline = deadline(session);
        if (deadline != null) {
            session.put("time_limit_seconds", timeLimitSeconds(session));
            session.put("expires_at", deadline.toString());
        }
        // Never expose correct answers while an assessment is in progress.
        session.put("questions", db.listQuestionsForSession(id, "completed".equals(session.get("status"))));
        session.put("answers", db.listAssessmentAnswersBySessionId(id));
        var snapshot = object(session.remove("context_snapshot"));
        if (!snapshot.isEmpty()) {
            session.put(
                "input_context",
                fields(
                    "jd_source",
                    snapshot.get("jd_source"),
                    "job_id",
                    snapshot.get("job_id"),
                    "resume_id",
                    snapshot.get("resume_id"),
                    "target_job_title",
                    snapshot.get("target_job_title")
                )
            );
        }

        boolean completed = "completed".equals(session.get("status"));
        if ((completed || Boolean.TRUE.equals(snapshot.get("hybrid_assessment")))
            && !array(snapshot.get("jd_skills")).isEmpty()) {
            List<?> skills = array(snapshot.get("report_skills"));
            if (skills.isEmpty()) {
                skills = array(snapshot.get("assessment_skills"));
            }
            if (skills.isEmpty()) {
                skills = array(snapshot.get("jd_skills"));
            }
            var evidence = db.assessmentEvidence(id);
            session.put("skill_coverage", AssessmentEvidence.coverage(skills, evidence));
            if (completed) {
                session.put("skill_evidence", AssessmentEvidence.report(skills, evidence));
            }
        }

        return session;
    }

    public Map<String, Object> budget(
        AssessmentRequest request) {
        user.requireRole("CANDIDATE");
        UUID owner = user.id();
        var prepared = request.questionCount() == null
            ? prepareForOwner(owner, request, AssessmentQuestionCount.DEFAULT)
            : prepareForOwner(owner, request);
        var skills = AssessmentEvidence.skills(
            prepared.skills(),
            array(prepared.input().get("jd_requirements")).stream().map(value -> object(value)).toList(),
            prepared.input().get("jd_skill_proficiency")
        );
        int count = AssessmentQuestionCount.from(prepared.input());
        int foundation = AssessmentQuestionCount.foundation(prepared.input());
        if (request.questionCount() == null) {
            if (request.foundationQuestionCount() != null) {
                throw ApiException.badRequest("Choose the total question count when setting the foundation count");
            }
            var recommendation = AssessmentEvidence.budget(skills, count, foundation);
            count = Math.min(
                AssessmentQuestionCount.MAXIMUM,
                ((Number) recommendation.get("recommended_question_count")).intValue()
            );
            foundation = Math.min(count - 1, ((Number) recommendation.get("recommended_foundation_count")).intValue());
        }
        var result = AssessmentEvidence.budget(skills, count, foundation);
        result.put(
            "deep_skill_options",
            skills.stream()
                .map(
                    skill -> fields(
                        "skill_name",
                        skill.get("skill_name"),
                        "required_level",
                        skill.get("required_level"),
                        "priority",
                        skill.get("priority"),
                        "mandatory_alternative",
                        skill.get("mandatory_alternative"),
                        "question_count",
                        AssessmentEvidence.MIN_DIRECT * (int) number(skill.get("required_level"), 2),
                        "foundation_count",
                        AssessmentEvidence.MIN_DIRECT
                    )
                ).toList()
        );
        return result;
    }

    public Map<String, Object> create(
        String target,
        UUID jobId) {
        return create(new AssessmentRequest(target, jobId));
    }

    public Map<String, Object> create(
        AssessmentRequest request) {
        user.requireRole("CANDIDATE");
        UUID owner = user.id();
        Prepared prepared = transactions.execute(status -> prepareForOwner(owner, request));
        Map<String, Object> generated =
            hybrid(prepared) ? generate(prepared) : ai.generate("ASSESSMENT_GENERATE", prepared.input());
        return transactions.execute(status -> persist(prepared, generated));
    }

    /** Prepare a small, server-authorized snapshot; workers never inherit request-thread identity. */
    public Prepared prepareForOwner(
        UUID owner,
        String target,
        UUID jobId) {
        return prepareForOwner(owner, new AssessmentRequest(target, jobId));
    }

    public Prepared prepareForOwner(
        UUID owner,
        AssessmentRequest request) {
        int count = request.questionCount() == null ? ai.assessmentQuestionCount() : request.questionCount();
        if (request.questionCount() != null
            && (count < AssessmentQuestionCount.MINIMUM || count > AssessmentQuestionCount.MAXIMUM)) {
            throw ApiException.badRequest("Invalid question count");
        }
        if (request.foundationQuestionCount() != null && (request.questionCount() == null
            || request.foundationQuestionCount() < 1 || request.foundationQuestionCount() > count
            || (request.deepSkills() == null && request.foundationQuestionCount() == count))) {
            throw ApiException.badRequest("Foundation and practical sections each need at least one question");
        }
        return prepareForOwner(
            owner,
            request,
            count >= AssessmentQuestionCount.MINIMUM ? count : AssessmentQuestionCount.DEFAULT
        );
    }

    private Prepared prepareForOwner(
        UUID owner,
        AssessmentRequest request,
        int questionCount) {
        if (!request.isContextValid() || (request.targetJobTitle() != null && request.targetJobTitle().length() > 255)
            || (request.jdText() != null
                && (request.jdText().strip().length() < 30 || request.jdText().length() > 50000))) {
            throw ApiException.badRequest("Select one stored JD or paste 30-50000 characters");
        }
        UUID jobId = request.jobId();
        String target = request.targetJobTitle();
        Map<String, Object> job = jobId == null
            ? fields(
                "job_title",
                target == null || target.isBlank() ? "Pasted JD" : target.strip(),
                "raw_content",
                request.jdText().strip()
            )
            : db.getMarketJobPostsById(jobId);
        String jobTitle = text(job.get("job_title")).strip();
        if (jobTitle.isBlank())
            throw ApiException.conflict("The selected job has no title to assess");
        if (target != null && !target.isBlank() && !SkillNames.normalize(target).equals(SkillNames.normalize(jobTitle)))
            throw ApiException.badRequest("The target career must match the selected job description");
        target = jobTitle;

        List<Map<String, Object>> jobSkills = jobId == null
            ? pastedSkills(request.jdText())
            : db.listMarketJobSkills(jobId).stream().filter(skill -> !text(skill.get("skill_name")).isBlank()).toList();
        if (jobSkills.isEmpty())
            throw ApiException.conflict(
                jobId == null
                    ? "No supported skills were recognized in the pasted JD; include explicit technical skill names"
                    : "The selected job needs extracted skills before generating an assessment"
            );
        List<String> jdSources = new ArrayList<>();
        for (String key : List
            .of("parsed_requirements", "parsed_responsibilities", "parsed_description", "raw_content")) {
            String value = text(job.get(key)).strip();
            if (!value.isBlank() && !jdSources.contains(value))
                jdSources.add(value);
        }
        if (jdSources.isEmpty())
            throw ApiException.conflict("The selected job has no job description to assess");

        String excerpt = compactJd(jdSources, jobSkills);
        var extraction = JobRequirementExtractor.forJob(job);
        Set<String> allowedSkills = new HashSet<>();
        jobSkills.forEach(skill -> allowedSkills.add(SkillNames.normalize(text(skill.get("skill_name")))));
        var jdRequirements = extraction.requirements().stream().filter(row -> !row.skills().isEmpty())
            .map(
                row -> fields(
                    "skills",
                    row.skills().stream().map(skill -> skill.name())
                        .filter(name -> allowedSkills.contains(SkillNames.normalize(name))).toList(),
                    "jd_evidence",
                    row.text(),
                    "importance",
                    row.importance(),
                    "relation",
                    row.relation(),
                    "status",
                    row.status()
                )
            ).filter(row -> !((List<?>) row.get("skills")).isEmpty()).toList();
        Map<String, Object> profile = db.findCandidateProfilesByUserId2(owner).orElse(Map.of());
        Map<String, Object> input = fields(
            "target_job_title",
            target,
            "job",
            fields("job_title", target, "role_category", job.get("role_category")),
            "jd_skills",
            jobSkills.stream()
                .map(skill -> fields("skill_name", skill.get("skill_name"), "is_required", skill.get("is_required")))
                .toList(),
            "jd_text",
            excerpt,
            "jd_text_is_excerpt",
            jdSources.stream().mapToInt(String::length).sum() > excerpt.length(),
            "profile",
            fields(
                "target_job_title",
                profile.get("target_job_title"),
                "years_experience",
                profile.get("years_experience")
            ),
            "foundation_count",
            5,
            "role_specific_count",
            5
        );
        Map<String, Object> resumeSnapshot = Map.of();
        input.put("jd_requirements", jdRequirements);
        input.put(
            "jd_skill_proficiency",
            com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillRubric.currentAnalysis(job)
        );
        input.put("requirement_extraction_version", extraction.version());
        input.put("skill_catalog_version", extraction.catalogVersion());
        if (request.resumeId() != null) {
            var resume = db.getResumeForOwner(request.resumeId(), owner);
            if (!"READY".equals(resume.get("status"))) {
                throw ApiException.conflict("Confirm CV data before generating an assessment");
            }
            String canonical = ResumeContent.canonicalText(mapper, resume);
            if (object(resume.get("structured_data")).isEmpty() && text(resume.get("raw_content")).isBlank()) {
                throw ApiException.conflict("The confirmed CV has no content to assess");
            }
            var declared = db.listResumeSkills(request.resumeId());
            resumeSnapshot = fields(
                "id",
                request.resumeId().toString(),
                "title",
                resume.get("title"),
                "language",
                resume.get("language"),
                "content_hash",
                resume.get("content_hash"),
                "canonical_text",
                canonical,
                "declared_skills",
                declared
            );
            input.put(
                "resume",
                fields(
                    "title",
                    resume.get("title"),
                    "language",
                    resume.get("language"),
                    "text",
                    canonical.substring(0, Math.min(canonical.length(), 16000)),
                    "text_is_excerpt",
                    canonical.length() > 16000,
                    "declared_skills",
                    declared
                )
            );
        }
        Map<String, Object> snapshot = fields(
            "version",
            "cv-jd-learning-proficiency-v3",
            "jd_requirements",
            jdRequirements,
            "requirement_extraction_version",
            extraction.version(),
            "skill_catalog_version",
            extraction.catalogVersion(),
            "owner_id",
            owner.toString(),
            "job_id",
            jobId == null ? null : jobId.toString(),
            "resume_id",
            request.resumeId() == null ? null : request.resumeId().toString(),
            "target_job_title",
            target,
            "jd_source",
            jobId == null ? "PASTED" : "CATALOG",
            "jd_identity",
            jobId == null ? LearningInputContext.hash(jdSources) : jobId.toString(),
            "jd_sources",
            jdSources,
            "jd_skills",
            jobSkills,
            "job",
            jobSnapshot(job),
            "resume",
            resumeSnapshot,
            "profile",
            input.get("profile")
        );
        input.put(AssessmentQuestionCount.INPUT_KEY, questionCount);
        if (questionCount != AssessmentQuestionCount.DEFAULT) {
            snapshot.put(AssessmentQuestionCount.INPUT_KEY, questionCount);
        }
        if (request.questionCount() != null) {
            int foundation = request.foundationQuestionCount() == null
                ? AssessmentQuestionCount.foundation(questionCount)
                : request.foundationQuestionCount();
            var assessmentSkills =
                AssessmentEvidence.skills(jobSkills, jdRequirements, input.get("jd_skill_proficiency"));
            if (request.deepSkills() != null) {
                var selected = new LinkedHashSet<>(request.deepSkills());
                var scoped = assessmentSkills.stream().filter(skill -> selected.contains(text(skill.get("skill_name"))))
                    .toList();
                if (selected.size() != request.deepSkills().size() || scoped.size() != selected.size()) {
                    throw ApiException.badRequest("Choose distinct skills from the selected JD");
                }
                var slots = new ArrayList<Map<String, Object>>();
                for (int level = 1; level <= 4; level++) {
                    for (var skill : scoped) {
                        if (level <= number(skill.get("required_level"), 2)) {
                            for (int item = 0; item < AssessmentEvidence.MIN_DIRECT; item++) {
                                slots.add(fields("skill_name", skill.get("skill_name"), "assessment_level", level));
                            }
                        }
                    }
                }
                if (slots.isEmpty() || slots.size() > 20 || slots.size() != questionCount
                    || foundation != scoped.size() * AssessmentEvidence.MIN_DIRECT) {
                    throw ApiException.badRequest("Choose a valid deep assessment group of up to 20 questions");
                }
                snapshot.put("deep_skills", List.copyOf(selected));
                snapshot.put("report_skills", assessmentSkills);
                input.put("question_slots", slots);
                input.put("jd_skills", scoped);
                assessmentSkills = scoped;
            }
            for (var context : List.of(snapshot, input)) {
                context.put("hybrid_assessment", true);
                context.put("foundation_question_count", foundation);
                context.put("assessment_skills", assessmentSkills);
            }
        }
        return new Prepared(
            owner,
            jobId,
            target,
            job,
            jobSkills,
            jdSources,
            input,
            request.resumeId(),
            LearningInputContext.hash(snapshot),
            snapshot
        );
    }

    public Prepared restoreForOwner(
        UUID owner,
        Map<String, Object> snapshot,
        String expectedHash) {
        var inputSnapshot = new LinkedHashMap<>(snapshot);
        inputSnapshot.remove("question_levels");
        if (!owner.toString().equals(text(snapshot.get("owner_id"))) || expectedHash == null
            || !expectedHash.equals(LearningInputContext.hash(inputSnapshot))) {
            throw ApiException
                .conflict("The learning input snapshot is unavailable or invalid; start a new assessment");
        }
        UUID job = LearningInputContext.optionalUuid(snapshot.get("job_id"));
        UUID resume = LearningInputContext.optionalUuid(snapshot.get("resume_id"));
        String pasted = job == null ? text(object(snapshot.get("job")).get("raw_content")) : null;
        Prepared current = prepareForOwner(
            owner,
            new AssessmentRequest(
                text(snapshot.get("target_job_title")),
                job,
                resume,
                pasted,
                Boolean.TRUE.equals(snapshot.get("hybrid_assessment")) ? AssessmentQuestionCount.from(snapshot) : null,
                Boolean.TRUE.equals(snapshot.get("hybrid_assessment"))
                    ? AssessmentQuestionCount.foundation(snapshot)
                    : null,
                snapshot.containsKey("deep_skills")
                    ? array(snapshot.get("deep_skills")).stream().map(item -> text(item)).toList()
                    : null
            ),
            AssessmentQuestionCount.from(snapshot)
        );
        if (!expectedHash.equals(current.inputHash())) {
            throw ApiException.conflict("CV, JD or assessment inputs changed; generate a new assessment");
        }
        return current;
    }

    private Map<String, Object> jobSnapshot(
        Map<String, Object> job) {
        return fields(
            "job_title",
            job.get("job_title"),
            "role_category",
            job.get("role_category"),
            "parsed_requirements",
            job.get("parsed_requirements"),
            "parsed_responsibilities",
            job.get("parsed_responsibilities"),
            "parsed_description",
            job.get("parsed_description"),
            "raw_content",
            job.get("raw_content")
        );
    }

    List<Map<String, Object>> pastedSkills(
        String description) {
        String html = "<p>" + HtmlUtils.htmlEscape(description).replace("\n", "</p><p>") + "</p>";
        Map<String, Map<String, Object>> found = new LinkedHashMap<>();
        for (var skill : JobPostingParser.extractSkills("", html, "")) {
            found.put(
                SkillNames.normalize(skill.name()),
                fields("skill_name", skill.name(), "is_required", skill.required())
            );
        }
        for (var skill : db.listActiveSkills()) {
            String name = text(skill.get("name"));
            if (!name.isBlank() && Pattern.compile(
                "(?<![\\p{L}\\p{N}_])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}_])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
            ).matcher(description).find()) {
                found.putIfAbsent(SkillNames.normalize(name), fields("skill_name", name, "is_required", true));
                found.get(SkillNames.normalize(name)).put("skill_id", skill.get("id"));
            }
        }
        if (found.size() > 50) {
            throw ApiException.badRequest("The pasted JD contains more than 50 recognized skills");
        }
        return found.values().stream().sorted(Comparator.comparing(row -> text(row.get("skill_name")))).toList();
    }

    private String compactJd(
        List<String> sources,
        List<Map<String, Object>> skills) {
        List<String> excerpts = new ArrayList<>();
        // Keep material from every JD section, then prioritize literal contexts around required skills.
        for (String source : sources) {
            excerpts.add(source.substring(0, Math.min(source.length(), 1800)));
        }
        for (Map<String, Object> skill : skills) {
            String name = text(skill.get("skill_name")).toLowerCase(Locale.ROOT);
            for (String source : sources) {
                int at = source.toLowerCase(Locale.ROOT).indexOf(name);
                if (at >= 0) {
                    excerpts.add(source.substring(Math.max(0, at - 150), Math.min(source.length(), at + 450)));
                    break;
                }
            }
        }
        StringBuilder result = new StringBuilder();
        for (String excerpt : excerpts) {
            if (result.indexOf(excerpt) >= 0 || result.length() + excerpt.length() + 2 > 12000) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append("\n\n");
            }
            result.append(excerpt);
        }
        return result.toString();
    }

    public Map<String, Object> generate(
        Prepared prepared) {
        if (!hybrid(prepared)) {
            return ai.generateForUser(prepared.owner(), "ASSESSMENT_GENERATE", prepared.input());
        }
        int total = AssessmentQuestionCount.from(prepared.input());
        if (AssessmentBatchPlan.needsBatches(total)) {
            return generateInBatches(prepared, total);
        }
        try {
            var generated = ai.generateForUser(prepared.owner(), "ASSESSMENT_GENERATE", prepared.input());
            validateHybrid(prepared, generated);
            return generated;
        } catch (HybridAssessmentValidator.InvalidAssessment | AiService.InvalidAssessmentOutput invalid) {
            var retryInput = new LinkedHashMap<>(prepared.input());
            retryInput.put("validation_feedback", invalid.getMessage());
            var retry = ai.generateForUser(prepared.owner(), "ASSESSMENT_GENERATE", retryInput);
            validateHybrid(prepared, retry);
            return retry;
        }
    }

    /**
     * Generates a large assessment in slices so each response fits the output-token limit. Each slice is validated
     * and retried once on its own; the merged set is then validated with the global rules.
     */
    private Map<String, Object> generateInBatches(
        Prepared prepared,
        int total) {
        List<Object> merged = new ArrayList<>();
        List<String> questionTexts = new ArrayList<>();
        for (var batch : AssessmentBatchPlan
            .plan(prepared.input(), total, AssessmentQuestionCount.foundation(prepared.input()))) {
            var input = new LinkedHashMap<>(prepared.input());
            input.put(AssessmentQuestionCount.INPUT_KEY, batch.size());
            input.put("foundation_question_count", batch.foundation());
            input.put(
                "batch_plan",
                fields(
                    "batch_number",
                    batch.number(),
                    "batch_count",
                    batch.count(),
                    "total_question_count",
                    total,
                    "multiple_answer_question_count",
                    batch.multipleAnswers(),
                    "required_primary_skills",
                    batch.requiredPrimarySkills()
                )
            );
            List<?> slots = array(prepared.input().get("question_slots"));
            if (!slots.isEmpty()) {
                var slice = slots.subList(batch.start(), batch.start() + batch.size());
                input.put("question_slots", slice);
                object(input.get("batch_plan")).put(
                    "required_primary_skills",
                    slice.stream().map(item -> object(item).get("skill_name")).distinct().toList()
                );
            }
            input.put("existing_question_texts", List.copyOf(questionTexts));
            List<?> questions;
            try {
                questions = validBatch(prepared.owner(), batch, input, questionTexts);
            } catch (HybridAssessmentValidator.InvalidAssessment | AiService.InvalidAssessmentOutput invalid) {
                input.put("validation_feedback", invalid.getMessage());
                questions = validBatch(prepared.owner(), batch, input, questionTexts);
            }
            merged.addAll(questions);
            questions.forEach(question -> questionTexts.add(text(object(question).get("question_text"))));
        }
        Map<String, Object> generated = fields("questions", merged);
        validateHybrid(prepared, generated);
        return generated;
    }

    private List<?> validBatch(
        UUID owner,
        AssessmentBatchPlan.Batch batch,
        Map<String, Object> input,
        List<String> existingQuestionTexts) {
        var generated = ai.generateForUser(owner, "ASSESSMENT_GENERATE", input);
        List<?> questions = array(generated.get("questions"));
        HybridAssessmentValidator.validateBatch(
            questions,
            input,
            batch.size(),
            batch.foundation(),
            batch.multipleAnswers(),
            array(object(input.get("batch_plan")).get("required_primary_skills")).stream().map(item -> text(item))
                .toList(),
            existingQuestionTexts
        );
        return questions;
    }

    private static boolean hybrid(
        Prepared prepared) {
        return Boolean.TRUE.equals(prepared.input().get("hybrid_assessment"));
    }

    private static List<Map<String, Object>> validateHybrid(
        Prepared prepared,
        Map<String, Object> generated) {
        try {
            return HybridAssessmentValidator.validate(
                array(generated.get("questions")),
                prepared.input(),
                AssessmentQuestionCount.from(prepared.input()),
                AssessmentQuestionCount.foundation(prepared.input())
            );
        } catch (HybridAssessmentValidator.InvalidAssessment invalid) {
            logRejectedAssessment(generated, invalid);
            throw invalid;
        }
    }

    private static void logRejectedAssessment(
        Map<String, Object> generated,
        ApiException invalid) {
        LOG.warn(
            "Assessment validation rejected: reason={}, response={}",
            invalid.getMessage(),
            generated.toString().replace("\r", "\\r").replace("\n", "\\n")
        );
    }

    /** Caller supplies the short publication transaction; no model call is made here. */
    public Map<String, Object> persist(
        Prepared prepared,
        Map<String, Object> generated) {
        UUID owner = prepared.owner();
        UUID jobId = prepared.jobId();
        List<Map<String, Object>> jobSkills = prepared.skills();
        List<?> questions = hybrid(prepared) ? validateHybrid(prepared, generated) : array(generated.get("questions"));
        if (!hybrid(prepared)) {
            try {
                AssessmentValidator.validateQuestions(
                    questions,
                    jobSkills,
                    prepared.sources(),
                    AssessmentQuestionCount.from(prepared.input())
                );
                if (prepared.resumeId() != null) {
                    AssessmentValidator.validateCandidateEvidence(
                        questions,
                        text(object(prepared.snapshot().get("resume")).get("canonical_text"))
                    );
                }
            } catch (ApiException invalid) {
                logRejectedAssessment(generated, invalid);
                throw invalid;
            }
        }
        restoreForOwner(owner, prepared.snapshot(), prepared.inputHash());
        if (jobId == null) {
            db.retirePastedContext(owner, prepared.resumeId(), text(prepared.snapshot().get("jd_identity")));
        } else {
            db.updateAssessmentSessionsByUserId(owner, jobId);
        }

        int foundation = (int) questions.stream().filter(q -> number(object(q).get("part"), 0) == 1).count();
        var snapshot = new LinkedHashMap<>(prepared.snapshot());
        snapshot.put(
            "question_levels",
            questions.stream().map(question -> (int) number(object(question).get("assessment_level"), 0)).toList()
        );

        UUID id = db.insertAssessmentSessions(
            fields(
                "user_id",
                owner,
                "target_job_title",
                prepared.target(),
                "market_job_id",
                jobId,
                "resume_id",
                prepared.resumeId(),
                "input_hash",
                prepared.inputHash(),
                "context_snapshot",
                db.json(snapshot),
                "job_role_category_snapshot",
                prepared.job().get("role_category"),
                "part1_count",
                foundation,
                "part2_count",
                questions.size() - foundation,
                "started_at",
                OffsetDateTime.now()
            )
        );

        List<Map<String, Object>> questionSkills = new ArrayList<>();
        int order = 1;

        for (Object raw : questions) {
            var q = object(raw);
            var jobSkill = jobSkills.stream()
                .filter(
                    s -> SkillNames.normalize(text(s.get("skill_name")))
                        .equals(SkillNames.normalize(text(q.get("related_skill_name"))))
                ).findFirst().orElseThrow();
            String skill = text(jobSkill.get("skill_name"));

            UUID questionId = db.insertAssessmentQuestions(
                fields(
                    "session_id",
                    id,
                    "sequence_order",
                    order++,
                    "part",
                    (int) number(q.get("part"), 1),
                    "question_text",
                    q.get("question_text"),
                    "options",
                    db.json(q.get("options")),
                    "correct_option",
                    q.get("correct_option"),
                    "related_skill_name",
                    skill,
                    "related_skill_id",
                    jobSkill.get("skill_id"),
                    "explanation",
                    q.get("explanation"),
                    "cv_evidence",
                    q.get("cv_evidence")
                )
            );
            List<?> mappings = hybrid(prepared)
                ? array(q.get("related_skills"))
                : List.of(
                    fields(
                        "skill_name",
                        skill,
                        "evidence_role",
                        "PRIMARY",
                        "assessment_level",
                        number(q.get("assessment_level"), 0),
                        "jd_evidence",
                        q.get("jd_evidence"),
                        "cv_evidence",
                        q.get("cv_evidence")
                    )
                );
            for (Object item : mappings) {
                var mapping = new LinkedHashMap<>(object(item));
                String name = text(mapping.get("skill_name"));
                var mappedSkill =
                    jobSkills.stream().filter(entry -> name.equals(entry.get("skill_name"))).findFirst().orElseThrow();
                int level = (int) number(mapping.get("assessment_level"), 0);
                Integer calibration = level >= 2 && level <= 4 ? level : null;
                if (number(q.get("part"), 0) == 1) {
                    calibration = 1;
                }
                mapping.put("assessment_level", calibration);
                mapping.put("question_id", questionId);
                mapping.put("skill_id", mappedSkill.get("skill_id"));
                questionSkills.add(mapping);
            }
        }

        db.insertQuestionSkills(questionSkills);
        return getForOwner(id, owner);
    }

    public record Prepared(
        UUID owner,
        UUID jobId,
        String target,
        Map<String, Object> job,
        List<Map<String, Object>> skills,
        List<String> sources,
        Map<String, Object> input,
        UUID resumeId,
        String inputHash,
        Map<String, Object> snapshot
    ) {
    }

    public static void validateQuestions(
        List<?> questions) {
        AssessmentValidator.validateQuestions(questions);
    }

    private static long timeLimitSeconds(
        Map<String, Object> session) {
        return SECONDS_PER_QUESTION
            * ((long) number(session.get("part1_count"), 0) + (long) number(session.get("part2_count"), 0));
    }

    private static Instant deadline(
        Map<String, Object> session) {
        Instant started = switch (session.get("started_at")) {
            case OffsetDateTime timestamp -> timestamp.toInstant();
            case java.util.Date timestamp -> timestamp.toInstant();
            case Instant timestamp -> timestamp;
            case null, default -> null;
        };
        long seconds = timeLimitSeconds(session);
        return started == null || seconds <= 0 ? null : started.plusSeconds(seconds);
    }

    private static boolean expired(
        Map<String, Object> session) {
        Instant deadline = deadline(session);
        return deadline != null && !Instant.now().isBefore(deadline);
    }

    @Transactional
    public Map<String, Object> answer(
        UUID sessionId,
        UUID questionId,
        String selected) {
        var session = db.getAssessmentSessionsByIdForUpdate(sessionId, user.id());
        if (!"in_progress".equals(session.get("status")))
            throw ApiException.conflict("Assessment already submitted");
        if (expired(session))
            throw ApiException.conflict("Assessment time has expired");
        var question = db.getAssessmentQuestionsById(questionId, sessionId);
        boolean multiple = Boolean.TRUE.equals(question.get("multiple_answers"));
        if (selected == null || !selected.matches(multiple ? "[ABCD]{0,4}" : "[ABCD]")) {
            throw ApiException.badRequest("Invalid answer options");
        }
        char[] labels = selected.toCharArray();
        java.util.Arrays.sort(labels);
        selected = new String(labels);
        if (!selected.matches("A?B?C?D?")) {
            throw ApiException.badRequest("Answer options must be distinct");
        }

        if (selected.isEmpty()) {
            db.deleteAssessmentAnswer(sessionId, questionId);
        } else {
            db.updateAssessmentAnswers(sessionId, questionId, selected);
        }

        return Map.of("question_id", questionId, "selected_option", selected);
    }

    @Transactional
    public Map<String, Object> submit(
        UUID id) {
        var session = db.getAssessmentSessionsByIdForUpdate(id, user.id());
        if ("completed".equals(session.get("status")))
            return get(id);
        if (!"in_progress".equals(session.get("status")))
            throw ApiException.conflict("Assessment cannot be submitted");

        long missing = ((Number) db.countAssessmentQuestionsBySessionId(id)).longValue();
        if (missing > 0 && !expired(session))
            throw ApiException.badRequest("Answer all questions before submitting");

        db.updateAssessmentAnswersByQuestionId(id);

        var scores = db.listAssessmentQuestionsByIsCorrect(id);
        syncSkillLevels(id, user.id(), session, scores);

        db.updateAssessmentSessionsById(db.json(scores), id);
        db.updateRoadmapsByUserId(user.id(), session.get("market_job_id"));

        return get(id);
    }

    private void syncSkillLevels(
        UUID id,
        UUID owner,
        Map<String, Object> session,
        List<Map<String, Object>> scores) {
        var questions = db.scoredQuestionsForProfile(id);
        var snapshot = object(session.get("context_snapshot"));
        Map<String, Integer> levels;
        if (Boolean.TRUE.equals(snapshot.get("hybrid_assessment"))) {
            levels = new HashMap<>();
            for (var result : AssessmentEvidence
                .report(array(snapshot.get("assessment_skills")), db.assessmentEvidence(id))) {
                if (result.get("confirmed_level") instanceof Integer level) {
                    levels.put(SkillNames.normalize(text(result.get("skill_name"))), level);
                }
            }
        } else {
            levels = AssessmentSkillLevels.measure(questions, array(snapshot.get("question_levels")));
        }
        if (levels.isEmpty()) {
            return;
        }
        var current = db.profileSkillLevels(owner);
        var profile = db.findCandidateProfilesByUserId2(owner).orElse(Map.of());
        var frontend = object(object(profile.get("preferences_json")).get("frontend"));
        var declaredLevels = array(frontend.get("detailedSkills"));
        Map<String, UUID> updated = new HashMap<>();
        for (var score : scores) {
            String skill = text(score.get("skill"));
            String key = SkillNames.normalize(skill);
            Integer achieved = levels.get(key);
            if (achieved == null) {
                continue;
            }
            if (achieved == 0) {
                continue;
            }
            score.put("assessed_level", achieved);
            var matching = current.stream().filter(row -> key.equals(SkillNames.normalize(text(row.get("name")))))
                .max(Comparator.comparingInt(row -> AssessmentSkillLevels.rank(text(row.get("proficiency_level")))));
            int savedRank =
                matching.map(row -> AssessmentSkillLevels.rank(text(row.get("proficiency_level")))).orElse(0);
            int declaredRank = declaredLevels.stream().map(value -> object(value))
                .filter(row -> key.equals(SkillNames.normalize(text(row.get("name")))))
                .mapToInt(row -> AssessmentSkillLevels.rank(text(row.get("level")))).max().orElse(0);
            if (Math.max(savedRank, declaredRank) > achieved) {
                score.put("profile_status", "KEPT_HIGHER");
                score.put("previous_profile_level", Math.max(savedRank, declaredRank));
                matching.ifPresent(row -> score.put("profile_skill_id", text(row.get("id"))));
                continue;
            }
            UUID skillId = updated.get(key);
            if (skillId == null) {
                skillId = matching.map(row -> uuid(row.get("id"))).orElseGet(
                    () -> questions.stream()
                        .filter(row -> key.equals(SkillNames.normalize(text(row.get("related_skill_name")))))
                        .map(row -> row.get("related_skill_id")).filter(Objects::nonNull).map(value -> uuid(value))
                        .findFirst().orElseGet(() -> {
                            String canonical = SkillCatalog.get().canonicalName(skill);
                            return db.ensureProfileSkill(canonical, ResumeInput.skillSlug(canonical));
                        })
                );
                if (db.applyProfileSkillLevel(owner, skillId, AssessmentSkillLevels.level(achieved), achieved) == 0) {
                    score.put("profile_status", "KEPT_HIGHER");
                    continue;
                }
                updated.put(key, skillId);
            }
            score.put("profile_status", "APPLIED");
            score.put("profile_skill_id", skillId.toString());
            score.put("profile_level", AssessmentSkillLevels.level(achieved));
        }
    }

    @Transactional
    public Map<String, Object> confirmLowerSkillLevel(
        UUID id,
        String skill) {
        UUID owner = user.id();
        var session = db.getAssessmentSessionsByIdForUpdate(id, owner);
        if (!"completed".equals(session.get("status"))) {
            throw ApiException.conflict("Complete the assessment first");
        }
        var scores = array(session.get("skill_scores")).stream().map(value -> object(value)).toList();
        var score = scores.stream().filter(row -> skill.equals(text(row.get("skill")))).findFirst()
            .orElseThrow(() -> ApiException.badRequest("Skill not found in assessment"));
        if ("APPLIED".equals(score.get("profile_status"))) {
            return get(id);
        }
        int level = (int) number(score.get("assessed_level"), 0);
        int previous = (int) number(score.get("previous_profile_level"), 0);
        if (!"KEPT_HIGHER".equals(score.get("profile_status")) || level < 1 || level >= previous) {
            throw ApiException.conflict("No lower assessed level is available for confirmation");
        }
        String key = SkillNames.normalize(skill);
        var current =
            db.profileSkillLevels(owner).stream().filter(row -> key.equals(SkillNames.normalize(text(row.get("name")))))
                .max(Comparator.comparingInt(row -> AssessmentSkillLevels.rank(text(row.get("proficiency_level")))));
        var profile = db.findCandidateProfilesByUserId2(owner).orElse(Map.of());
        var frontend = object(object(profile.get("preferences_json")).get("frontend"));
        int declared = array(frontend.get("detailedSkills")).stream().map(value -> object(value))
            .filter(row -> key.equals(SkillNames.normalize(text(row.get("name")))))
            .mapToInt(row -> AssessmentSkillLevels.rank(text(row.get("level")))).max().orElse(0);
        int saved = current.map(row -> AssessmentSkillLevels.rank(text(row.get("proficiency_level")))).orElse(0);
        if (Math.max(saved, declared) != previous) {
            throw ApiException.conflict("The skill level has changed since this assessment");
        }
        String canonical = SkillCatalog.get().canonicalName(skill);
        UUID skillId = current.map(row -> uuid(row.get("id")))
            .orElseGet(() -> db.ensureProfileSkill(canonical, ResumeInput.skillSlug(canonical)));
        if (db.applyProfileSkillLevel(owner, skillId, AssessmentSkillLevels.level(level), previous) == 0) {
            throw ApiException.conflict("The skill level has changed since this assessment");
        }
        score.put("profile_status", "APPLIED");
        score.put("profile_skill_id", skillId.toString());
        score.put("profile_level", AssessmentSkillLevels.level(level));
        db.updateConfirmedSkillScores(id, db.json(scores));
        db.updateRoadmapsByUserId(owner, session.get("market_job_id"));
        return get(id);
    }
}
