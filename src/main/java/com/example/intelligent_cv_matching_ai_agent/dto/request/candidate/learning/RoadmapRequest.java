package com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.learning;

import jakarta.validation.constraints.*;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnore;

public record RoadmapRequest(
    @Size(max = 255)
    String targetJobTitle,
    UUID jobId,
    UUID resumeId,
    UUID assessmentId,
    @Size(min = 30, max = 50000)
    String jdText
) {

    public RoadmapRequest(
        String targetJobTitle,
        UUID jobId,
        UUID resumeId,
        UUID assessmentId) {
        this(targetJobTitle, jobId, resumeId, assessmentId, null);
    }

    @AssertTrue(message = "Select a stored JD or a completed CV/JD assessment")
    @JsonIgnore
    public boolean isContextValid() {
        return jdText == null
            ? jobId != null || assessmentId != null
            : jobId == null && assessmentId == null && resumeId == null && jdText.strip().length() >= 30
                && jdText.length() <= 50000;
    }
}
