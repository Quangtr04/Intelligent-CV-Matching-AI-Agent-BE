package com.example.intelligent_cv_matching_ai_agent.service.guest.identity;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.response.shared.resume.ResumeTemplatePreviewResponse;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumePdfHtml;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.service.shared.identity.TokenService;

import com.example.intelligent_cv_matching_ai_agent.security.shared.AuthThrottle;

import org.springframework.stereotype.Service;
import com.example.intelligent_cv_matching_ai_agent.repository.guest.identity.GuestSessionRepository;
import org.springframework.beans.factory.annotation.Value;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.text;

@Service
public class GuestSessionService {

    private final GuestSessionRepository db;

    private final GuestAccess guest;

    private final AuthThrottle throttle;

    private final int tokenLimit;

    public GuestSessionService(
        GuestSessionRepository db,
        GuestAccess guest,
        AuthThrottle throttle,
        @Value("${app.guest.token-limit:10000}")
        int tokenLimit) {
        this.db = db;
        this.guest = guest;
        this.throttle = throttle;
        this.tokenLimit = tokenLimit;
    }

    public Map<String, Object> create(
        String remoteAddress) {
        throttle.check("guest:" + remoteAddress, 3, 86400);
        String raw = TokenService.random("g_");
        OffsetDateTime expires = OffsetDateTime.now().plusHours(24);

        UUID id = db.insertGuestSessions(
            Map.of(
                "session_key",
                TokenService.hash(raw),
                "token_limit",
                tokenLimit,
                "token_used",
                0,
                "created_at",
                OffsetDateTime.now(),
                "expires_at",
                expires
            )
        );

        return Map.of("id", id, "sessionKey", raw, "tokenLimit", tokenLimit, "tokenUsed", 0, "expiresAt", expires);
    }

    public java.util.List<Map<String, Object>> demos(
        String key) {
        guest.require(key);

        return db.listResumesByIsDemo();
    }

    public java.util.List<Map<String, Object>> templates(
        String key) {
        guest.require(key);

        return db.listResumeTemplatesByIsActive();
    }

    public ResumeTemplatePreviewResponse previewTemplate(
        String key,
        UUID id,
        ResumePreviewRequest request) {
        var template = templates(key).stream().filter(row -> id.equals(row.get("id"))).findFirst()
            .orElseThrow(() -> ApiException.notFound("Trial CV template not found"));
        return ResumePdfHtml.preview(
            Map.of(
                "language",
                request.language() == null ? "vi" : request.language(),
                "structured_data",
                ResumeData.normalize(request.structuredData() == null ? Map.of() : request.structuredData())
            ),
            text(template.get("html_content")),
            text(template.get("css_content"))
        );
    }
}
