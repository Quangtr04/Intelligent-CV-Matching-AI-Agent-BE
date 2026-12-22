package com.example.intelligent_cv_matching_ai_agent.dto.response.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumePlaceholders.Metadata;
import java.util.List;

public record ResumeTemplatePreviewResponse(
    String html,
    List<Metadata> placeholders
) {
}
