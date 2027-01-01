package com.example.intelligent_cv_matching_ai_agent.dto.request.consultant.consultation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record CareerReportRequest(
    @NotNull
    @Min(0)
    @Max(Long.MAX_VALUE - 1)
    Long expectedVersion,
    @NotNull
    @Pattern(regexp = "DRAFT|PUBLISHED|UNPUBLISHED")
    String status,
    @Size(max = 9)
    Map<String, Object> content
) {
}
