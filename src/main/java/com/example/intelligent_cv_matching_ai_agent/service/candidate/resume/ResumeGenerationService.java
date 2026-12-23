package com.example.intelligent_cv_matching_ai_agent.service.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumePlaceholders;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeGenerationRepository;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeRepository;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.service.shared.jobs.JobService;
import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeGenerationData;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeTemplateCareerMatch;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeIdentity;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeInput;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.jobs.QuickJobMatcher;
import com.example.intelligent_cv_matching_ai_agent.util.shared.FlowSupport;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.JobRequirementExtractor;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

@Service
public class ResumeGenerationService {

    private static final int MAX_JD = 30_000;

    private static final String ANALYSIS_FEATURE = "CV_JD_ANALYSIS";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ResumeGenerationRepository sessions;

    private final ResumeRepository resumeData;

    private final ResumeService resumes;

    private final JobService jobs;

    private final AiService ai;

    private final ResumeFileExtractor extractor;

    private final CurrentUser current;

    public ResumeGenerationService(
        ResumeGenerationRepository sessions,
        ResumeRepository resumeData,
        ResumeService resumes,
        JobService jobs,
        AiService ai,
        ResumeFileExtractor extractor,
        CurrentUser current) {
        this.sessions = sessions;
        this.resumeData = resumeData;
        this.resumes = resumes;
        this.jobs = jobs;
        this.ai = ai;
        this.extractor = extractor;
        this.current = current;
    }

    public Map<String, Object> extract(
        MultipartFile file) {
        owner();
        String filename = text(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".pdf") && !filename.endsWith(".docx")) {
            throw ApiException.badRequest("JD files must be PDF or DOCX");
        }
        var extracted = extractor.extract(file);
        return Map.of("jd_text", validatedJd(extracted.text()), "filename", extracted.filename());
    }

    public Map<String, Object> start(
        UUID jobId,
        String customText,
        String language) {
        return start(jobId, customText, language, true, "", "");
    }

    public Map<String, Object> prepare(
        UUID jobId,
        String customText,
        String language,
        String position,
        String careerCategory) {
        return start(jobId, customText, language, false, position, careerCategory);
    }

    private Map<String, Object> start(
        UUID jobId,
        String customText,
        String language,
        boolean analyze,
        String position,
        String careerCategory) {
        UUID owner = owner();
        if ((jobId == null) == (customText == null)) {
            throw ApiException.badRequest("Choose an existing job or enter a custom JD");
        }
        String lang = ResumeInput.language(language);
        Map<String, Object> job = jobId == null ? Map.of() : jobs.job(jobId);
        if (jobId != null && !"ACTIVE".equals(job.get("status"))) {
            throw ApiException.notFound("Job is no longer available");
        }
        String jd = jobId == null ? validatedJd(customText) : existingJd(job);
        var templates = availableTemplates(owner, lang);
        if (templates.isEmpty()) {
            throw ApiException.conflict("No suitable CV templates are available for this language");
        }
        if (!analyze) {
            String requirements = text(job.get("parsed_requirements"));
            var experience = QuickJobMatcher.experienceComparison(
                QuickJobMatcher
                    .fromProfile(resumeData.findCandidateProfilesByUserId(owner).orElseGet(Map::of), List.of())
                    .yearsExperience(),
                requirements.isBlank() ? jd : requirements
            );
            var analysis = fields(
                "job_title",
                jobId == null ? text(position).strip() : text(job.get("job_title")),
                "job_category",
                jobId == null ? text(careerCategory).strip() : text(job.get("role_category")),
                "company",
                text(job.get("company_name")),
                "template_ids",
                List.copyOf(templates.keySet()),
                "experience_comparison",
                experience
            );
            return createSession(owner, jobId, jd, lang, analysis, FlowSupport.hash("cv-prepare\n" + jd));
        }
        List<Map<String, Object>> hints = jobId == null
            ? List.of()
            : JobRequirementExtractor.forJob(job).requirements().stream().limit(30)
                .map(row -> fields("text", excerpt(row.text(), 500), "importance", row.importance())).toList();
        var metadata = templates.values().stream().map(this::templateFacts).toList();
        int templateCount = Math.min(ai.cvTemplateCount(), templates.size());
        var input = fields(
            "jd_text",
            jd,
            "known_job",
            fields(
                "title",
                job.get("job_title"),
                "company",
                job.get("company_name"),
                "level",
                job.get("parsed_seniority"),
                "category",
                job.get("role_category")
            ),
            "known_requirements",
            hints,
            "templates",
            metadata,
            "template_count",
            templateCount,
            "language",
            lang
        );
        String key = FlowSupport
            .hash("cv-jd-v2\n" + ai.cacheFingerprint(ANALYSIS_FEATURE) + "\n" + JSON.writeValueAsString(input));
        Map<String, Object> analysis =
            sessions.cachedAnalysis(owner, key).map(row -> object(row.get("analysis"))).orElseGet(
                () -> ResumeGenerationData
                    .analysis(ai.generate(ANALYSIS_FEATURE, input), templates.keySet(), templateCount)
            );
        String jobTitle = text(job.get("job_title"));
        if (!jobTitle.isBlank()) {
            analysis = new LinkedHashMap<>(analysis);
            analysis.put("job_title", jobTitle);
        }
        return createSession(owner, jobId, jd, lang, analysis, key);
    }

    private Map<String, Object> createSession(
        UUID owner,
        UUID jobId,
        String jd,
        String lang,
        Map<String, Object> analysis,
        String key) {
        UUID id = sessions.insert(
            fields(
                "user_id",
                owner,
                "source_type",
                jobId == null ? "CUSTOM_JD" : "EXISTING_JOB",
                "job_id",
                jobId,
                "jd_text",
                jd,
                "language",
                lang,
                "analysis",
                sessions.json(analysis),
                "analysis_key",
                key
            )
        );
        return view(id);
    }

    public Map<String, Object> view(
        UUID id) {
        UUID owner = owner();
        Map<String, Object> row = new LinkedHashMap<>(sessions.owned(id, owner, false));
        row.remove("user_id");
        row.remove("generation_hash");
        row.remove("analysis_key");
        var templates = recommended(row, owner).values();
        var metadata = object(row.get("analysis"));
        if (metadata.containsKey("experience_comparison")) {
            String category = text(metadata.get("job_category"));
            if (!metadata.containsKey("job_category") && row.get("job_id") != null) {
                try {
                    category = text(jobs.job(uuid(row.get("job_id"))).get("role_category"));
                } catch (ApiException error) {
                    if (error.status() != 404)
                        throw error;
                }
            }
            row.put("templates", rankByCareer(templates, category, text(metadata.get("job_title"))));
        } else {
            row.put("templates", templates);
        }
        return row;
    }

    public List<Map<String, Object>> recommendationsForJob(
        UUID jobId) {
        UUID owner = owner();
        var job = jobs.job(jobId);
        if (!"ACTIVE".equals(job.get("status"))) {
            throw ApiException.notFound("Job is no longer available");
        }
        return rankByCareer(
            resumes.templatesWithAccess(owner),
            text(job.get("role_category")),
            text(job.get("job_title"))
        );
    }

    private static List<Map<String, Object>> rankByCareer(
        Collection<Map<String, Object>> templates,
        String category,
        String title) {
        return templates.stream().map(template -> {
            var ranked = new LinkedHashMap<>(template);
            ranked.put(
                "career_match_score",
                ResumeTemplateCareerMatch.score(text(template.get("career_path")), category, title)
            );
            return (Map<String, Object>) ranked;
        }).sorted(
            java.util.Comparator.comparingInt(
                (
                    Map<String, Object> template) -> (int) template.get("career_match_score")
            ).reversed()
        ).toList();
    }

    @Transactional
    public Map<String, Object> select(
        UUID id,
        UUID templateId) {
        UUID owner = owner();
        var row = sessions.owned(id, owner, true);
        if (row.get("resume_id") != null) {
            throw ApiException.conflict("A CV has already been generated for this session");
        }
        if (!recommended(row, owner).containsKey(templateId.toString())) {
            throw ApiException.badRequest("Choose a recommended CV template");
        }
        resumes.requireAllowedTemplate(templateId);
        sessions.selectTemplate(id, templateId);
        return view(id);
    }

    public Map<String, Object> candidate(
        UUID id) {
        UUID owner = owner();
        var session = sessions.owned(id, owner, false);
        var template = selectedTemplate(session, owner);
        var facts = ResumeData.normalize(Map.of());
        var identity = resumeData.getCvIdentity(owner);
        var missing = new ArrayList<String>();
        for (String field : List.of("full_name", "date_of_birth", "phone", "email")) {
            if (text(identity.get(field)).isBlank()) {
                missing.add(field);
            }
        }
        List<String> identityMissing = List.copyOf(missing);
        ResumeIdentity.populateAvailable(facts, identity);
        String position = text(object(session.get("analysis")).get("job_title"));
        if (!position.isBlank()) {
            facts.put("position", position);
        }
        var sections = sections(template);
        for (String section : sections) {
            Object value = facts.get(section);
            if (value instanceof Collection<?> list ? list.isEmpty() : text(value).isBlank()) {
                missing.add(section);
            }
        }
        return fields(
            "title",
            "",
            "language",
            session.get("language"),
            "template_id",
            template.get("id"),
            "structured_data",
            facts,
            "missing_fields",
            missing,
            "missing_identity",
            identityMissing
        );
    }

    @Transactional
    public Map<String, Object> generate(
        UUID id,
        Map<String, Object> request) {
        UUID owner = owner();
        var session = sessions.owned(id, owner, true);
        var template = selectedTemplate(session, owner);
        UUID templateId = uuid(template.get("id"));
        String language = text(session.get("language"));
        String title = ResumeInput.requiredTitle(request);
        var facts = ResumeData.normalize(ResumeInput.document(request));
        ResumeIdentity.fromProfile(facts, resumeData.getCvIdentity(owner), language, false);
        String position = text(object(session.get("analysis")).get("job_title"));
        if (!position.isBlank()) {
            facts.put("position", position);
        }
        var resumeId = ResumeInput.optionalUuid(session.get("resume_id"));
        String hash = FlowSupport.hash(JSON.writeValueAsString(List.of(title, facts)));
        if (resumeId != null && !Boolean.TRUE.equals(request.get("regenerate"))
            && Objects.equals(hash, session.get("generation_hash"))) {
            return resumes.get(resumeId);
        }
        if (resumeId != null && !Set.of("DRAFT", "REVIEW_REQUIRED").contains(resumes.owned(resumeId).get("status"))) {
            throw ApiException.conflict("Regeneration is available only before confirming the CV");
        }
        List<String> sentences = sentences(text(facts.get("summary")), language);
        var presentation = object(facts.get("frontend_fields"));
        if (sentences.isEmpty()
            && ResumeGenerationData.SECTIONS.stream().allMatch(section -> array(facts.get(section)).isEmpty())
            && ResumeGenerationData.PRESENTATION_SECTIONS.stream()
                .allMatch(section -> array(presentation.get(section)).isEmpty())) {
            throw ApiException.badRequest("Add CV facts such as a summary, skills, education or work experience");
        }
        Map<String, Object> candidate = new LinkedHashMap<>();
        ResumeGenerationData.SECTIONS.forEach(section -> candidate.put(section, facts.get(section)));
        ResumeGenerationData.PRESENTATION_SECTIONS
            .forEach(section -> candidate.put(section, array(presentation.get(section))));
        candidate.put("summary_sentences", sentences);
        candidate.put("target_position", facts.get("position"));
        var order = ai.generate(
            "CV_BUILD",
            fields(
                "fact_order",
                true,
                "jd_text",
                session.get("jd_text"),
                "jd_analysis",
                session.get("analysis"),
                "template",
                templateFacts(template),
                "candidate_facts",
                candidate,
                "language",
                language
            )
        );
        var tailored = ResumeGenerationData.tailor(facts, order);
        var saved = resumes.saveTailoredDraft(resumeId, title, language, templateId, tailored);
        sessions.generated(id, uuid(saved.get("id")), hash);
        return saved;
    }

    private UUID owner() {
        current.requireRole("CANDIDATE");
        return current.id();
    }

    private Map<String, Object> selectedTemplate(
        Map<String, Object> session,
        UUID owner) {
        var template = recommended(session, owner).get(text(session.get("template_id")));
        if (template == null) {
            throw ApiException.conflict("Select an available CV template for this session");
        }
        resumes.requireAllowedTemplate(uuid(template.get("id")));
        return template;
    }

    private Map<String, Map<String, Object>> recommended(
        Map<String, Object> session,
        UUID owner) {
        var available = availableTemplates(owner, text(session.get("language")));
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        for (Object id : array(object(session.get("analysis")).get("template_ids"))) {
            var row = available.get(text(id));
            if (row != null) {
                result.put(text(id), row);
            }
        }
        return result;
    }

    private Map<String, Map<String, Object>> availableTemplates(
        UUID owner,
        String language) {
        Map<String, Map<String, Object>> available = new LinkedHashMap<>();
        for (var template : resumes.templatesWithAccess(owner)) {
            String lang = text(template.get("language"));
            String source = text(template.get("html_content"));
            var html = Jsoup.parse(source);
            if ((lang.isBlank() || "both".equals(lang) || lang.equals(language))
                && (ResumePlaceholders.dynamic(source) || !html.select("[data-cv-field=fullName]").isEmpty()
                    && !html.select("[data-cv-field=contact]").isEmpty() && !sections(template).isEmpty())) {
                available.put(text(template.get("id")), template);
            }
        }
        return available;
    }

    private Map<String, Object> templateFacts(
        Map<String, Object> row) {
        return fields(
            "id",
            row.get("id"),
            "name",
            row.get("name"),
            "career_path",
            row.get("career_path"),
            "description",
            row.get("description"),
            "sections",
            sections(row)
        );
    }

    private Set<String> sections(
        Map<String, Object> template) {
        Set<String> supported = new LinkedHashSet<>();
        Jsoup.parse(text(template.get("html_content"))).select("[data-cv-section]")
            .forEach(slot -> supported.add(slot.attr("data-cv-section")));
        for (Object raw : array(template.get("placeholders"))) {
            String key = text(object(raw).get("id"));
            supported.add(switch (key) {
                case "professionalSummary" -> "summary";
                case "experiences" -> "experience";
                default -> key;
            });
        }
        supported.retainAll(Set.of("summary", "experience", "education", "skills", "projects", "certifications"));
        return supported;
    }

    private static String existingJd(
        Map<String, Object> job) {
        String original = text(job.get("original_content"));
        if ("HTML".equalsIgnoreCase(text(job.get("original_content_format")))) {
            original = Jsoup.parse(original).wholeText();
        }
        if (original.isBlank()) {
            original = text(job.get("raw_content"));
        }
        if (original.isBlank()) {
            original = String.join(
                "\n",
                text(job.get("parsed_description")),
                text(job.get("parsed_requirements")),
                text(job.get("parsed_responsibilities"))
            );
        }
        return validatedJd(original);
    }

    private static String validatedJd(
        String value) {
        String jd = ResumeData.text(value, "jd_text", MAX_JD).strip();
        if (jd.isBlank()) {
            throw ApiException.badRequest("The job description contains no readable text");
        }
        return jd;
    }

    private static String excerpt(
        String value,
        int max) {
        return value.substring(0, Math.min(max, value.length()));
    }

    private static List<String> sentences(
        String summary,
        String language) {
        BreakIterator breaks = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language));
        breaks.setText(summary);
        List<String> result = new ArrayList<>();
        int start = breaks.first();
        for (int end = breaks.next(); end != BreakIterator.DONE; start = end, end = breaks.next()) {
            String sentence = summary.substring(start, end).strip();
            if (!sentence.isEmpty()) {
                result.add(sentence);
            }
        }
        return result;
    }
}
