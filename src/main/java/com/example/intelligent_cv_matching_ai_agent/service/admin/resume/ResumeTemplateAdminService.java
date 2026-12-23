package com.example.intelligent_cv_matching_ai_agent.service.admin.resume;

import com.example.intelligent_cv_matching_ai_agent.dto.request.admin.resume.ResumeTemplatePackagesRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.request.admin.resume.ResumeTemplatePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.request.admin.resume.ResumeTemplateRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.request.admin.resume.ResumeTemplateStatusRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.response.shared.resume.ResumeTemplatePreviewResponse;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.repository.admin.resume.ResumeTemplateAdminRepository;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.service.admin.monitoring.AuditService;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplateHtml;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumePlaceholders;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumePdfHtml;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeWordDocument;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResumeTemplateAdminService {

    private static final List<String> DEFAULT_TIER_CODES = List.of("FREE", "BASIC", "PRO");

    private final ResumeTemplateAdminRepository db;

    private final CurrentUser user;

    private final AuditService audit;

    public ResumeTemplateAdminService(
        ResumeTemplateAdminRepository db,
        CurrentUser user,
        AuditService audit) {
        this.db = db;
        this.user = user;
        this.audit = audit;
    }

    public List<Map<String, Object>> list(
        int limit,
        int offset) {
        user.requireStaffOrOperationsRole();
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100000) {
            throw ApiException.badRequest("limit must be 1..100 and offset must be 0..100000");
        }
        return db.list(limit, offset);
    }

    public Map<String, Object> get(
        UUID id) {
        user.requireStaffOrOperationsRole();
        return db.get(id);
    }

    public List<ResumePlaceholders.LibraryEntry> placeholders() {
        user.requireStaffOrOperationsRole();
        return ResumePlaceholders.library();
    }

    public ResumeTemplatePreviewResponse preview(
        ResumeTemplatePreviewRequest request) {
        user.requireStaffOrOperationsRole();
        if (request.structuredData() == null)
            return ResumePdfHtml.samplePreview(request.htmlContent(), request.cssContent(), request.language());
        Map<String, Object> data = ResumeData.normalize(request.structuredData());
        Map<String, Object> resume = Map.of(
            "title",
            "CV preview",
            "language",
            request.language() == null ? "vi" : request.language(),
            "structured_data",
            data
        );
        return ResumePdfHtml.preview(resume, request.htmlContent(), request.cssContent());
    }

    @Transactional
    public Map<String, Object> create(
        ResumeTemplateRequest request) {
        return create(request, null);
    }

    @Transactional
    public Map<String, Object> create(
        ResumeTemplateRequest request,
        MultipartFile document) {
        user.requireStaffOrOperationsRole();
        byte[] word = wordDocument(document);
        UUID id = db.create(normalized(request));
        if (word != null)
            db.saveWordDocument(id, word);
        Map<String, Object> after = db.get(id);
        audit.record("CREATE_RESUME_TEMPLATE", "RESUME_TEMPLATE", id, null, after);
        return after;
    }

    @Transactional
    public Map<String, Object> update(
        UUID id,
        ResumeTemplateRequest request) {
        return update(id, request, null);
    }

    @Transactional
    public Map<String, Object> update(
        UUID id,
        ResumeTemplateRequest request,
        MultipartFile document) {
        user.requireStaffOrOperationsRole();
        Map<String, Object> values = normalized(request);
        Map<String, Object> before = db.lock(id);
        byte[] word = wordDocument(document);
        db.update(id, values);
        if (word != null)
            db.saveWordDocument(id, word);
        Map<String, Object> after = db.get(id);
        audit.record("UPDATE_RESUME_TEMPLATE", "RESUME_TEMPLATE", id, before, after);
        return after;
    }

    @Transactional
    public void delete(
        UUID id) {
        user.requireStaffOrOperationsRole();
        Map<String, Object> before = db.lock(id);
        if (!db.deleteUnused(id)) {
            throw ApiException.conflict("CV hoặc phiên tạo CV đang dùng mẫu này. Bạn có thể tắt mẫu.");
        }
        audit.record("DELETE_RESUME_TEMPLATE", "RESUME_TEMPLATE", id, before, null);
    }

    @Transactional
    public Map<String, Object> status(
        UUID id,
        ResumeTemplateStatusRequest request) {
        user.requireStaffOrOperationsRole();
        if (request == null || request.active() == null) {
            throw ApiException.badRequest("active must be a boolean");
        }
        Map<String, Object> before = db.lock(id);
        if (request.active().equals(before.get("is_active"))) {
            return before;
        }
        db.status(id, request.active());
        Map<String, Object> after = db.get(id);
        audit.record("UPDATE_RESUME_TEMPLATE_STATUS", "RESUME_TEMPLATE", id, before, after);
        return after;
    }

    @Transactional
    public Map<String, Object> packages(
        UUID id,
        ResumeTemplatePackagesRequest request) {
        user.requireStaffOrOperationsRole();
        if (request == null || request.allowedTierCodes() == null || request.allowedTierCodes().isEmpty()) {
            throw ApiException.badRequest("allowedTierCodes must contain at least one subscription tier code");
        }
        List<String> tiers = normalizeTierCodes(request.allowedTierCodes(), true);
        Map<String, Object> before = db.lock(id);
        db.packages(id, tiers);
        Map<String, Object> after = db.get(id);
        audit.record("UPDATE_RESUME_TEMPLATE_PACKAGES", "RESUME_TEMPLATE", id, before, after);
        return after;
    }

    private static byte[] wordDocument(
        MultipartFile document) {
        if (document == null)
            return null;
        if (document.getSize() > ResumeFileExtractor.MAX_BYTES)
            throw new ApiException(413, "Word template exceeds 10 MB");
        try {
            byte[] bytes = document.getBytes();
            if (ResumePowerPoint.MIME.equals(ResumeFileExtractor.documentMime(bytes))) {
                ResumePowerPoint.validateTemplate(bytes);
            } else {
                ResumeWordDocument.validateTemplate(bytes);
            }
            return bytes;
        } catch (IOException error) {
            throw ApiException.badRequest("Could not read the Word template");
        }
    }

    private Map<String, Object> normalized(
        ResumeTemplateRequest request) {
        if (request == null || request.active() == null || request.trialEnabled() == null) {
            throw ApiException.badRequest("active and trialEnabled must be booleans");
        }
        if (!Set.of("vi", "en", "both").contains(request.language() == null ? "" : request.language())) {
            throw ApiException.badRequest("Template language must be vi, en or both");
        }
        var template = ResumePlaceholders.compile(request.htmlContent());
        String css = ResumeTemplateHtml.normalizeCss(request.cssContent());
        ResumeTemplateHtml.withCss(template.html(), css);
        List<String> tiers = normalizeTierCodes(request.allowedTierCodes(), false);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", text(request.name(), "name", 150, true));
        String careerPath = text(request.careerPath(), "careerPath", 150, false);
        values.put("career_path", careerPath.isEmpty() ? null : careerPath);
        values.put("language", request.language());
        values.put("description", text(request.description(), "description", 2000, false));
        values.put("is_active", request.active());
        values.put("is_trial_enabled", request.trialEnabled());
        values.put("html_content", template.html());
        values.put("css_content", css);
        values.put("placeholders", template.placeholders());
        values.put("allowed_tier_codes", tiers);
        return values;
    }

    private List<String> normalizeTierCodes(
        List<String> codes,
        boolean required) {
        if (codes == null) {
            if (required) {
                throw ApiException.badRequest("allowedTierCodes must contain at least one subscription tier code");
            }
            return DEFAULT_TIER_CODES;
        }
        if (codes.isEmpty() || codes.size() > 50) {
            throw ApiException.badRequest("allowedTierCodes must contain between 1 and 50 tier codes");
        }
        List<String> known = db.subscriptionTierCodes();
        Set<String> validCodes =
            known == null || known.isEmpty() ? Set.copyOf(DEFAULT_TIER_CODES) : new LinkedHashSet<>(known);
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : codes) {
            if (raw == null || raw.isBlank()) {
                throw ApiException.badRequest("Subscription tier code must not be blank");
            }
            String code = raw.strip().toUpperCase(Locale.ROOT);
            if (!code.matches("[A-Z0-9_]{1,30}") || !validCodes.contains(code)) {
                throw ApiException.badRequest("Unsupported subscription tier code: " + code);
            }
            normalized.add(code);
        }
        return new ArrayList<>(normalized);
    }

    private String text(
        String value,
        String field,
        int maximum,
        boolean required) {
        if (value != null && value.indexOf('\0') >= 0) {
            throw ApiException.badRequest(field + " must not contain a NUL character");
        }
        String normalized = value == null ? "" : value.trim();
        if ((required && normalized.isEmpty()) || normalized.length() > maximum) {
            throw ApiException.badRequest(
                field + " must " + (required ? "be present and " : "") + "contain at most " + maximum + " characters"
            );
        }
        return normalized;
    }
}
