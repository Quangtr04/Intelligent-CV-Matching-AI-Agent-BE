package com.example.intelligent_cv_matching_ai_agent.service.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.response.shared.resume.ResumeTemplatePreviewResponse;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;

import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.jobs.SkillCatalog;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeTextParser;

import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiResponseCache;
import com.example.intelligent_cv_matching_ai_agent.service.shared.resume.LocalResumeFileStorage;
import com.example.intelligent_cv_matching_ai_agent.service.shared.resume.ResumeFileStorage;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ExtractedResume;
import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.ai.AISupportRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.response.candidate.resume.ResumeDownloadResponse;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Duration;
import java.util.*;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeContent;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumePdfHtml;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeContentQuality;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeIdentity;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeInput;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeWritingQuality;
import com.example.intelligent_cv_matching_ai_agent.util.shared.FlowSupport;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.CvSupportResponseSchema;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.array;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.object;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.text;

@Service
public class ResumeService {

    private final ResumeRepository db;

    private final CurrentUser current;

    private final AiService ai;

    private final ResumeFileExtractor extractor;

    private final ObjectMapper mapper;

    private final ResumeFileStorage storage;

    private final AiResponseCache responseCache;

    public ResumeService(
        ResumeRepository db,
        CurrentUser current,
        AiService ai,
        ResumeFileExtractor extractor,
        ObjectMapper mapper,
        String storage) {
        this(db, current, ai, extractor, mapper, new LocalResumeFileStorage(storage), null);
    }

    public ResumeService(
        ResumeRepository db,
        CurrentUser current,
        AiService ai,
        ResumeFileExtractor extractor,
        ObjectMapper mapper,
        String storage,
        ObjectProvider<StringRedisTemplate> redis) {
        this(db, current, ai, extractor, mapper, new LocalResumeFileStorage(storage), redis);
    }

    public ResumeService(
        ResumeRepository db,
        CurrentUser current,
        AiService ai,
        ResumeFileExtractor extractor,
        ObjectMapper mapper,
        ResumeFileStorage storage) {
        this(db, current, ai, extractor, mapper, storage, null);
    }

    @Autowired
    public ResumeService(
        ResumeRepository db,
        CurrentUser current,
        AiService ai,
        ResumeFileExtractor extractor,
        ObjectMapper mapper,
        ResumeFileStorage storage,
        ObjectProvider<StringRedisTemplate> redis) {
        this.db = db;
        this.current = current;
        this.ai = ai;
        this.extractor = extractor;
        this.mapper = mapper;
        this.storage = storage;
        this.responseCache = new AiResponseCache(redis);
    }

    public List<Map<String, Object>> templates() {
        return db.listResumeTemplatesByIsActive();
    }

    public List<Map<String, Object>> templatesWithAccess() {
        return templatesWithAccess(current.id());
    }

    List<Map<String, Object>> templatesWithAccess(
        UUID owner) {
        String tier = currentTemplateTier(owner);
        return templates().stream().map(template -> {
            Map<String, Object> annotated = new LinkedHashMap<>(template);
            annotated.put("can_use", permittedTemplate(template, tier));
            annotated.put("requires_paid_plan", !permittedTemplate(template, "FREE"));
            annotated.put("current_tier_code", tier);
            return annotated;
        }).toList();
    }

    public Map<String, Object> activeTemplate(
        UUID id) {
        return db.findResumeTemplateById(id).filter(row -> Boolean.TRUE.equals(row.get("is_active")))
            .orElseThrow(() -> ApiException.notFound("CV template not found"));
    }

    public ResumeTemplatePreviewResponse samplePreview(
        UUID id,
        String language) {
        var template = activeTemplate(id);
        String templateLanguage = text(template.get("language"));
        return ResumePdfHtml.samplePreview(
            text(template.get("html_content")),
            text(template.get("css_content")),
            "both".equals(templateLanguage) ? ResumeInput.language(language) : templateLanguage
        );
    }

    @Transactional(readOnly = true)
    public ResumeTemplatePreviewResponse previewDraft(
        UUID id,
        ResumePreviewRequest request) {
        UUID user = current.id();
        var template = activeTemplate(id);
        requireAllowedTemplate(template);
        String language = ResumeInput.language(request.language());
        Map<String, Object> data =
            ResumeData.normalize(request.structuredData() == null ? Map.of() : request.structuredData());
        if (request.structuredData() == null) {
            ResumeIdentity.populateAvailable(data, db.getCvIdentity(user));
            db.findCandidateProfilesByUserId(user).ifPresent(profile -> {
                data.put("summary", text(profile.get("profile_summary")));
                data.put("position", text(profile.get("current_job_title")));
            });
        }
        return renderPreview(Map.of("language", language, "structured_data", data), template);
    }

    public ResumeTemplatePreviewResponse preview(
        UUID id) {
        Map<String, Object> resume = owned(id);
        return renderPreview(resume, savedTemplateWithAccess(resume));
    }

    public void requireSavedTemplateAccess(
        UUID id) {
        savedTemplateWithAccess(owned(id));
    }

    private Map<String, Object> savedTemplateWithAccess(
        Map<String, Object> resume) {
        UUID template = ResumeInput.optionalUuid(resume.get("template_id"));
        if (template == null)
            return Map.of();
        Map<String, Object> row = db.findResumeTemplateById(template).orElse(Map.of());
        requireAllowedTemplate(row);
        return row;
    }

    private ResumeTemplatePreviewResponse renderPreview(
        Map<String, Object> resume,
        Map<String, Object> template) {
        return ResumePdfHtml.preview(resume, text(template.get("html_content")), text(template.get("css_content")));
    }

    public List<Map<String, Object>> list() {
        return db.listResumesByUserId(current.id());
    }

    public Map<String, Object> owned(
        UUID id) {
        Map<String, Object> resume = db.getResumesById(id);
        current.owns(resume, "user_id");

        return resume;
    }

    public Map<String, Object> get(
        UUID id) {
        Map<String, Object> resume = new LinkedHashMap<>(owned(id));
        UUID template = ResumeInput.optionalUuid(resume.get("template_id"));
        resume.put("template", template == null ? null : db.findResumeTemplateById(template).orElse(null));
        String original = text(resume.get("original_file_url"));
        if (original.endsWith(".pdf")) {
            resume.put("original_document_format", "pdf");
        }
        resume.put(
            "has_word_document",
            Boolean.TRUE.equals(object(resume.get("template")).get("has_word_document")) || original.endsWith(".docx")
                || original.endsWith(".pdf") || original.endsWith(".pptx")
        );
        resume.put("experiences", db.listResumeExperiencesByResumeId(id));
        resume.put("educations", db.listResumeEducationsByResumeId(id));
        resume.put("projects", db.listResumeProjectsByResumeId(id));
        resume.put("certifications", db.listResumeCertificationsByResumeId(id));
        resume.put("skills", db.listResumeSkillsByResumeId(id));
        resume.put("parse_results", db.listResumeParseResultsByResumeId(id));

        return resume;
    }

    @Transactional
    public Map<String, Object> upload(
        MultipartFile file,
        String title,
        String language) {
        UUID user = current.id();
        String lang = ResumeInput.language(language);
        String requestedTitle = title == null || title.isBlank() ? null : ResumeData.text(title, "title", 255);

        ExtractedResume extracted = extractor.extract(file);

        String effectiveTitle = requestedTitle == null ? extracted.filename() : requestedTitle;
        String extension = extracted.filename().substring(extracted.filename().lastIndexOf('.'));
        String fileKey = UUID.randomUUID() + extension.toLowerCase(Locale.ROOT);
        Map<String, Object> structured = ResumeData.normalize(ResumeTextParser.parse(extracted.text()));
        ResumeIdentity.fromProfile(structured, db.getCvIdentity(user), lang, true);
        write(fileKey, extracted.bytes(), extracted.mimeType());

        Map<String, Object> values = new LinkedHashMap<>();
        values.put("user_id", user);
        values.put("title", effectiveTitle);
        values.put("source", "UPLOAD");
        values.put("status", "REVIEW_REQUIRED");
        values.put("language", lang);
        values.put("file_name", extracted.filename());
        values.put("file_url", fileKey);
        values.put("original_file_url", fileKey);
        values.put("mime_type", extracted.mimeType());
        values.put("file_size_bytes", extracted.bytes().length);
        values.put("raw_content", extracted.text());
        values.put("structured_data", db.json(structured));
        values
            .put("content_hash", ResumeContent.contentHash(mapper, effectiveTitle, lang, extracted.text(), structured));
        if ("application/pdf".equals(extracted.mimeType())) {
            values.put(
                "pdf_input_hash",
                ResumePdfHtml.inputHash(
                    mapper,
                    Map.of(
                        "title",
                        effectiveTitle,
                        "language",
                        lang,
                        "raw_content",
                        extracted.text(),
                        "structured_data",
                        structured
                    ),
                    ""
                )
            );
        }

        UUID id = db.insertResumes(values);

        Map<String, Object> parse = new LinkedHashMap<>();
        parse.put("resume_id", id);
        parse.put("parser_name", extracted.parser() + "_RULES");
        parse.put("parser_version", "1");
        parse.put("ocr_used", extracted.ocrUsed());
        parse.put("raw_text", extracted.text());
        parse.put("extracted_data", db.json(structured));
        parse.put("normalized_data", db.json(structured));
        parse.put("status", "COMPLETED");

        db.insertResumeParseResults(parse);

        return get(id);
    }

    @Transactional
    public Map<String, Object> create(
        Map<String, Object> input,
        boolean generated) {
        current.id();
        String title = ResumeInput.requiredTitle(input), lang = ResumeInput.language(input.get("language"));
        String raw = Optional.ofNullable(input.get("raw_content")).map(v -> ResumeData.text(v, "raw_content", 200_000))
            .orElse("");
        UUID template = ResumeInput.optionalUuid(input.get("template_id"));

        if (template != null)
            requireAllowedTemplate(template);

        Map<String, Object> structured;

        if (generated) {
            Map<String, Object> safe = new LinkedHashMap<>(input);
            safe.remove("fact_order");
            safe.put("career_profile", db.findCandidateProfilesByUserId(current.id()).orElse(Map.of()));
            structured = ResumeData.normalize(ai.generate("CV_BUILD", safe));
        } else {
            structured = ResumeData.normalize(ResumeInput.document(input));
            ResumeIdentity.fromProfile(structured, db.getCvIdentity(current.id()), lang, false);
        }

        return storeResume(title, lang, template, raw, structured, generated);
    }

    @Transactional
    public Map<String, Object> saveTailoredDraft(
        UUID existingId,
        String title,
        String language,
        UUID template,
        Map<String, Object> structured) {
        requireAllowedTemplate(template);
        if (existingId == null) {
            return storeResume(title, language, template, "", structured, true);
        }
        Map<String, Object> currentResume = db.getResumesByIdForUpdate(existingId);
        current.owns(currentResume, "user_id");
        if (!Set.of("DRAFT", "REVIEW_REQUIRED").contains(currentResume.get("status"))) {
            throw ApiException.conflict("Regeneration is available only before confirming the CV");
        }
        return update(
            existingId,
            Map.of("title", title, "template_id", template.toString(), "structured_data", structured)
        );
    }

    private Map<String, Object> storeResume(
        String title,
        String lang,
        UUID template,
        String raw,
        Map<String, Object> structured,
        boolean generated) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("user_id", current.id());
        values.put("template_id", template);
        values.put("title", title);
        values.put("source", generated ? "AI_BUILDER" : "MANUAL");
        values.put("status", generated ? "REVIEW_REQUIRED" : "DRAFT");
        values.put("language", lang);
        values.put("structured_data", db.json(structured));
        values.put("raw_content", raw);
        values.put("content_hash", ResumeContent.contentHash(mapper, title, lang, raw, structured));

        return get(db.insertResumes(values));
    }

    @Transactional
    public Map<String, Object> update(
        UUID id,
        Map<String, Object> input) {
        boolean templateChanged = input.containsKey("template_id");
        Map<String, Object> before = templateChanged ? db.getResumesByIdForUpdate(id) : owned(id);
        if (templateChanged)
            current.owns(before, "user_id");
        if ("ARCHIVED".equals(before.get("status").toString()))
            throw ApiException.conflict("Archived CV cannot be edited");

        UUID template = templateChanged ? ResumeInput.optionalUuid(input.get("template_id")) : null;
        if (template != null)
            requireAllowedTemplate(template);

        boolean contentProvided = input.containsKey("title") || input.containsKey("language")
            || input.containsKey("raw_content") || input.containsKey("structured_data");
        if (templateChanged && !contentProvided) {
            db.updateResumeTemplateById(template, id);
            return get(id);
        }

        Map<String, Object> data = input.containsKey("structured_data")
            ? ResumeData.normalize(ResumeInput.document(input))
            : ResumeData.normalize(object(before.get("structured_data")));
        String raw = input.containsKey("raw_content")
            ? ResumeData.text(input.get("raw_content"), "raw_content", 200_000)
            : Objects.toString(before.get("raw_content"), "");
        String title = input.containsKey("title") ? ResumeInput.requiredTitle(input) : before.get("title").toString();
        String lang = input.containsKey("language")
            ? ResumeInput.language(input.get("language"))
            : Objects.toString(before.get("language"), "vi");
        if (input.containsKey("structured_data")) {
            applyProfileIdentity(before, data, lang);
        }
        String newHash = ResumeContent.contentHash(mapper, title, lang, raw, data);
        boolean changed = !Objects.equals(before.get("content_hash"), newHash);

        db.updateResumesById(
            title,
            lang,
            raw,
            db.json(data),
            newHash,
            changed ? "REVIEW_REQUIRED" : before.get("status").toString(),
            changed,
            id
        );

        if (templateChanged)
            db.updateResumeTemplateById(template, id);

        if (changed)
            invalidate(id);

        return get(id);
    }

    @Transactional
    public Map<String, Object> confirm(
        UUID id,
        Map<String, Object> input) {
        db.getUsersByIdForUpdate(current.id());
        Map<String, Object> before = owned(id);
        if ("ARCHIVED".equals(before.get("status").toString()))
            throw ApiException.conflict("Archived CV cannot be confirmed");
        savedTemplateWithAccess(before);

        Map<String, Object> data = ResumeData.normalize(
            input.containsKey("structured_data") ? ResumeInput.document(input) : object(before.get("structured_data"))
        );
        String raw = input.containsKey("raw_content")
            ? ResumeData.text(input.get("raw_content"), "raw_content", 200_000)
            : Objects.toString(before.get("raw_content"), "");
        if (input.containsKey("structured_data")) {
            applyProfileIdentity(before, data, Objects.toString(before.get("language"), "vi"));
        }
        boolean hasContent = !raw.isBlank() || !Objects.toString(data.get("summary"), "").isBlank()
            || List.of("experience", "education", "projects", "certifications", "skills").stream()
                .anyMatch(k -> !((List<?>) data.get(k)).isEmpty())
            || List.of("awards", "languages").stream()
                .anyMatch(k -> !array(object(data.get("frontend_fields")).get(k)).isEmpty());
        if (!hasContent)
            throw ApiException.badRequest("Review and complete CV content before confirmation");

        String newHash = ResumeContent.contentHash(
            mapper,
            before.get("title").toString(),
            Objects.toString(before.get("language"), "vi"),
            raw,
            data
        );
        replaceSections(id, data);

        if (!Objects.equals(newHash, before.get("content_hash")))
            invalidate(id);

        boolean primary = Boolean.TRUE.equals(input.get("is_primary")) || Boolean.TRUE.equals(before.get("is_primary"));

        if (primary)
            db.updateResumesByUserId(current.id());

        db.updateResumesById2(db.json(data), raw, newHash, primary, id);

        return get(id);
    }

    private void applyProfileIdentity(
        Map<String, Object> before,
        Map<String, Object> data,
        String language) {
        if ("UPLOAD".equals(before.get("source"))) {
            ResumeIdentity.preserve(data, object(before.get("structured_data")));
        } else if ("MANUAL".equals(before.get("source"))) {
            ResumeIdentity.fromProfile(data, db.getCvIdentity(current.id()), language, false);
        }
    }

    @Transactional
    public Map<String, Object> primary(
        UUID id) {
        db.getUsersByIdForUpdate(current.id());
        Map<String, Object> resume = owned(id);
        if (!"READY".equals(resume.get("status").toString()))
            throw ApiException.conflict("Only a confirmed CV may be primary");

        db.updateResumesByUserId2(current.id());
        db.updateResumesById3(id);

        return get(id);
    }

    @Transactional
    public void archive(
        UUID id) {
        owned(id);

        db.updateResumesById4(id);
        invalidate(id);
    }

    @Transactional
    public Map<String, Object> analyze(
        UUID id) {

        Map<String, Object> resume = owned(id);

        if (!"READY".equals(resume.get("status").toString()))
            throw ApiException.conflict("Confirm the CV before analysis");

        boolean useAi = ai.enabled();
        String mode = useAi ? "AI_QUALITY" : "RULE_BASED";
        Map<String, Object> input = Map.of(
            "resume",
            ResumeWritingQuality.source(resume),
            "resume_text",
            canonicalText(resume),
            "language",
            Objects.toString(resume.get("language"), "vi")
        );
        String inputHash = FlowSupport.hash(
            mapper.writeValueAsString(
                List.of(
                    mode,
                    useAi ? Objects.toString(ai.provider(), "") : "rules",
                    useAi ? Objects.toString(ai.model(), "") : "rules-v1",
                    useAi ? "gemini-output-v1:" + Objects.toString(ai.cacheFingerprint("CV_ANALYZE"), "") : "",
                    ResumeWritingQuality.RUBRIC_VERSION,
                    ResumeContentQuality.RUBRIC_VERSION,
                    input
                )
            )
        );
        Map<String, String> cacheIdentity =
            Map.of("user_id", current.id().toString(), "resume_id", id.toString(), "input_hash", inputHash);
        String cacheKey = "edunexus:resume-analysis:response:v1:" + current.id() + ":" + id + ":" + inputHash;
        Optional<Map<String, Object>> cached =
            responseCache.read(cacheKey, cacheIdentity).filter(row -> validCachedAnalysis(row, id, mode));
        if (cached.isPresent()) {
            Map<String, Object> response = new LinkedHashMap<>(cached.get());
            response.put("cached", true);
            return response;
        }

        Map<String, Object> result = useAi ? ai.generateResumeAts(input) : ResumeContent.baseline(resume);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("resume_id", id);
        fields.put("analysis_type", mode);
        fields.put("overall_score", result.getOrDefault("overall_score", result.get("content_score")));
        fields.put("ats_score", result.get("ats_score"));
        fields.put("summary", result.get("summary"));
        fields.put("strengths_json", db.json(result.getOrDefault("strengths", List.of())));
        fields.put("issues_json", db.json(result.getOrDefault("issues", List.of())));
        if (useAi) {
            Map<String, Object> writingQuality = new LinkedHashMap<>(object(result.get("writing_quality")));
            writingQuality.put("content_score", result.get("content_score"));
            fields.put("writing_quality_json", db.json(writingQuality));
            fields.put("content_quality_json", db.json(result.get("content_quality")));
        }
        fields.put("model_name", useAi ? result.get("_model") : "rules-v1");

        UUID analysis = db.insertResumeAnalyses(fields);

        Object suggestions = result.get("suggestions");

        if (suggestions instanceof List<?> rows)
            for (Object value : rows)
                if (value instanceof Map<?, ?> row) {
                    Map<String, Object> suggestion = new LinkedHashMap<>();
                    suggestion.put("analysis_id", analysis);

                    for (String col : List
                        .of("category", "severity", "original_content", "suggested_content", "explanation"))
                        if (row.get(col) != null)
                            suggestion.put(col, row.get(col));

                    db.insertResumeAnalysisSuggestions(suggestion);
                }

        Map<String, Object> response = analysis(analysis, id);
        response.put("cached", false);
        responseCache.putAfterCommit(cacheKey, cacheIdentity, response, Duration.ofHours(24));
        return response;
    }

    private boolean validCachedAnalysis(
        Map<String, Object> response,
        UUID resumeId,
        String mode) {
        if (!resumeId.toString().equals(Objects.toString(response.get("resume_id"), ""))
            || !mode.equals(response.get("analysis_type")) || !(response.get("suggestions") instanceof List<?>))
            return false;
        try {
            UUID.fromString(Objects.toString(response.get("id"), ""));
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public List<Map<String, Object>> analyses(
        UUID id) {
        owned(id);

        return db.listResumeAnalysesByResumeId(id).stream().map(ResumeWritingQuality::expose).toList();
    }

    public Map<String, Object> analysis(
        UUID analysisId,
        UUID resumeId) {
        Map<String, Object> resume = owned(resumeId);
        Map<String, Object> result = ResumeWritingQuality.expose(db.getResumeAnalysesById(analysisId, resumeId));
        result.put("suggestions", db.listResumeAnalysisSuggestionsByAnalysisId(analysisId));
        result.put("response_language", Objects.toString(resume.get("language"), "vi"));

        return result;
    }

    public String canonicalText(
        Map<String, Object> resume) {
        return ResumeContent.canonicalText(mapper, resume);
    }

    Map<String, Object> wordReview(
        UUID id,
        String source) {
        Map<String, Object> resume = new LinkedHashMap<>(owned(id));
        Map<String, Object> data = ResumeData.normalize(ResumeTextParser.parse(source));
        ResumeIdentity.fromProfile(data, db.getCvIdentity(current.id()), text(resume.get("language")), true);
        resume.put("structured_data", data);
        return resume;
    }

    byte[] readStoredFile(
        String key) {
        try {
            return storage.read(key);
        } catch (Exception error) {
            throw ApiException.notFound("Stored CV file is unavailable");
        }
    }

    public ResumeDownloadResponse download(
        UUID id,
        boolean text) {
        Map<String, Object> resume = owned(id);

        if (!text && resume.get("file_url") != null) {
            try {
                return new ResumeDownloadResponse(
                    storage.read(resume.get("file_url").toString()),
                    resume.get("file_name").toString(),
                    resume.get("mime_type").toString()
                );
            } catch (Exception ex) {
                throw ApiException.notFound("Stored CV file is unavailable");
            }
        }

        return new ResumeDownloadResponse(
            canonicalText(resume).getBytes(StandardCharsets.UTF_8),
            resume.get("title").toString().replaceAll("[^\\p{L}\\p{N}_-]", "_") + ".txt",
            "text/plain; charset=UTF-8"
        );
    }

    private void replaceSections(
        UUID resume,
        Map<String, Object> data) {
        for (String section : List.of("experience", "education", "projects", "certifications")) {
            db.deleteSection(section, resume);
            List<String> columns = switch (section) {
                case "experience" ->
                    List.of("company_name", "job_title", "start_date", "end_date", "is_current", "description");
                case "education" -> List.of("school_name", "degree", "major", "start_date", "end_date", "description");
                case "projects" -> List
                    .of("project_name", "role", "description", "technologies", "project_url", "start_date", "end_date");
                case "certifications" -> List.of("name", "issuer", "issue_date", "expiry_date", "credential_url");
                default -> throw new IllegalArgumentException("Unsupported CV section: " + section);
            };

            for (Object item : (List<?>) data.get(section)) {
                Map<String, Object> source = object(item);
                Map<String, Object> values = new LinkedHashMap<>();
                values.put("resume_id", resume);

                // Editor IDs and presentation-only fields remain in structured_data,
                // while relational rows receive generated UUIDs and real table columns.
                for (String col : columns) {
                    Object value = source.get(col);
                    if (value == null)
                        continue;
                    if (col.endsWith("_date"))
                        values.put(col, LocalDate.parse(value.toString()));
                    else if (col.equals("technologies"))
                        values.put(col, db.json(value));
                    else
                        values.put(col, value);
                }

                db.insertSection(section, values);
            }
        }

        db.deleteResumeSkillsByResumeId(resume);

        Set<UUID> seen = new HashSet<>();
        Set<String> skillNames = new HashSet<>();
        SkillCatalog catalog = SkillCatalog.get();

        for (Object item : (List<?>) data.get("skills")) {
            Map<String, Object> row = object(item);
            UUID skill = ResumeInput.optionalUuid(row.get("skill_id"));

            String name;
            if (skill != null) {
                name = text(db.getSkillsById(skill).get("name"));
            } else {
                name = row.get("name").toString();
                name = catalog.resolve(name).filter(entry -> entry.type().equals("LANGUAGE"))
                    .map(SkillCatalog.Skill::name).orElse(catalog.consolidatedName(name));
                skill = (UUID) db.readSkills(name, ResumeInput.skillSlug(name));
            }
            skillNames.add(catalog.comparisonKey(name));

            if (seen.add(skill))
                db.updateResumeSkills(
                    resume,
                    skill,
                    row.get("proficiency_level"),
                    row.get("years_experience"),
                    "REVIEWED"
                );
        }

        for (String name : ResumeData.languageSkillNames(data)) {
            if (!skillNames.add(catalog.comparisonKey(name)))
                continue;
            UUID skill = (UUID) db.readSkills(name, ResumeInput.skillSlug(name));
            if (seen.add(skill))
                db.updateResumeSkills(resume, skill, null, null, "REVIEWED");
        }
    }

    void requireAllowedTemplate(
        UUID templateId) {
        requireAllowedTemplate(db.getResumeTemplatesById(templateId));
    }

    void requireTemplatePreviewAccess(
        UUID templateId) {
        requireAllowedTemplate(activeTemplate(templateId));
    }

    private void requireAllowedTemplate(
        Map<String, Object> row) {
        if (row == null) {
            return;
        }
        List<?> allowed = array(row.get("allowed_tier_codes"));
        if (!allowed.isEmpty() && !permittedTemplate(row, currentTemplateTier(current.id()))) {
            String tiers = allowed.stream().map(Objects::toString).collect(java.util.stream.Collectors.joining(", "));
            throw ApiException.forbidden("This CV template requires an active subscription: " + tiers);
        }
    }

    private String currentTemplateTier(
        UUID owner) {
        return db.findEffectiveSubscriptionTierCode(owner).map(t -> Objects.toString(t.get("tier_code"), "FREE"))
            .orElse("FREE");
    }

    private boolean permittedTemplate(
        Map<String, Object> template,
        String tier) {
        List<?> allowed = array(template.get("allowed_tier_codes"));
        return allowed.isEmpty() || allowed.stream().anyMatch(code -> tier.equalsIgnoreCase(text(code).strip()));
    }

    private void invalidate(
        UUID id) {
        db.updateRoadmapsByGapAnalysisId(id);
    }

    private void write(
        String key,
        byte[] bytes,
        String mimeType) {
        try {
            storage.store(key, bytes, mimeType);

            if (TransactionSynchronizationManager.isSynchronizationActive())
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

                    @Override
                    public void afterCompletion(
                        int status) {
                        if (status == STATUS_ROLLED_BACK)
                            storage.delete(key);
                    }
                });
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(503, "CV storage is unavailable");
        }
    }

    public Map<String, Object> aiSupport(
        AISupportRequest input) {
        current.id();
        boolean rewrite = input.field() != null && !input.field().isBlank();
        if (rewrite && (input.currentText() == null || input.currentText().isBlank())) {
            throw ApiException.badRequest("Enter content before requesting a rewrite");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("question", input.question());
        data.put("is_urgent", input.urgent());
        Map<String, Object> resume = input.resumeId() == null ? Map.of() : owned(input.resumeId());
        data.put(
            "language",
            ResumeInput.language(input.language() == null ? resume.get("language") : input.language())
        );
        if (!rewrite && !resume.isEmpty()) {
            Map<String, Object> source = ResumeWritingQuality.source(resume);
            if ("REVIEWED_STRUCTURED".equals(source.get("content_authority"))) {
                source.remove("raw_text");
            }
            data.put("resume", source);
        }
        Map<String, Object> section = new LinkedHashMap<>();
        if (rewrite) {
            section.put("field", input.field());
            data.put(
                "section_instruction",
                "Rewrite only section.current_text. Use the target position to guide emphasis. "
                    + "Preserve the supplied facts and do not add skills, responsibilities, achievements, or metrics."
            );
        }
        for (Map.Entry<String, String> entry : Map.of(
            "current_text",
            Objects.toString(input.currentText(), ""),
            "position",
            Objects.toString(input.position(), ""),
            "title",
            Objects.toString(input.title(), ""),
            "subtitle",
            Objects.toString(input.subtitle(), ""),
            "background",
            Objects.toString(input.background(), "")
        ).entrySet()) {
            if (!entry.getValue().isBlank()
                && (!rewrite || "current_text".equals(entry.getKey()) || "position".equals(entry.getKey()))) {
                section.put(entry.getKey(), entry.getValue());
            }
        }
        if (!rewrite && input.skills() != null && !input.skills().isEmpty()) {
            section.put("skills", List.copyOf(input.skills()));
        }
        data.put("section", section);

        Map<String, Object> result = ai.generate("CV_AI_SUPPORT", data);
        try {
            CvSupportResponseSchema.validateProposal(result, data);
        } catch (IllegalArgumentException failure) {
            throw new ApiException(502, "AI CV support returned an invalid proposal: " + failure.getMessage());
        }
        return result;
    }
}
