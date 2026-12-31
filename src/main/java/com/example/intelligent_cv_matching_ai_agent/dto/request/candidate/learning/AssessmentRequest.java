package com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.learning;

import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnore;

public record AssessmentRequest(
    @Size(max = 255)
    String targetJobTitle,
    UUID jobId,
    UUID resumeId,
    @Size(min = 30, max = 50000)
    String jdText,
    @Min(2)
    @Max(80)
    Integer questionCount,
    @Min(1)
    Integer foundationQuestionCount,
    @Size(min = 1, max = 10)
    List<@NotBlank @Size(max = 150) String> deepSkills
) {

    public AssessmentRequest(
        String targetJobTitle,
        UUID jobId) {
        this(targetJobTitle, jobId, null, null);
    }

    public AssessmentRequest(
        String targetJobTitle,
        UUID jobId,
        UUID resumeId,
        String jdText) {
        this(targetJobTitle, jobId, resumeId, jdText, null, null);
    }

    @AssertTrue(message = "Choose question counts with deep skills")
    @JsonIgnore
    public boolean isDeepConfigurationValid() {
        return deepSkills == null || (questionCount != null && foundationQuestionCount != null);
    }

    public AssessmentRequest(
        String targetJobTitle,
        UUID jobId,
        UUID resumeId,
        String jdText,
        Integer questionCount,
        Integer foundationQuestionCount) {
        this(targetJobTitle, jobId, resumeId, jdText, questionCount, foundationQuestionCount, null);
    }

    @AssertTrue(message = "Select one stored JD or paste a JD with a target job title; CV is optional")
    @JsonIgnore
    public boolean isContextValid() {
        boolean pasted = jdText != null && !jdText.isBlank();
        return (jobId != null) != pasted;
    }

    @Override
    public String toString() {
        return "AssessmentRequest[targetJobTitle=" + targetJobTitle + ", jobId=" + jobId + ", resumeId=" + resumeId
            + ", jdText=[REDACTED]]";
    }
}
