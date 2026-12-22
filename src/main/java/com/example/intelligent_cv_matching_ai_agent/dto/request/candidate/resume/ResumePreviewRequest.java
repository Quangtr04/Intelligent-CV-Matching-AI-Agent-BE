package com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume;

import jakarta.validation.constraints.Pattern;
import java.util.Map;

public record ResumePreviewRequest(
    @Pattern(regexp = "vi|en")
    String language,
    Map<String, Object> structuredData
) {
}
