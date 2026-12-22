package com.example.intelligent_cv_matching_ai_agent.dto.request.admin.resume;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record ResumeTemplatePreviewRequest(
    @NotBlank
    @Size(max = 200000)
    String htmlContent,
    @Size(max = 50000)
    String cssContent,
    @Pattern(regexp = "vi|en")
    String language,
    Map<String, Object> structuredData
) {
}
