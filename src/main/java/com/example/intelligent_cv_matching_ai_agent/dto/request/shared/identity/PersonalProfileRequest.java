package com.example.intelligent_cv_matching_ai_agent.dto.request.shared.identity;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

/** Validated input for the identity API. */
public record PersonalProfileRequest(
    @NotBlank
    @Size(max = 255)
    String fullName,
    @Size(max = 2000)
    String avatarUrl,
    @Pattern(regexp = "vi|en")
    String preferredLanguage,
    @Size(max = 255)
    String githubUrl,
    @Past
    LocalDate dateOfBirth,
    @Size(max = 32)
    @Pattern(regexp = "(?:(?:\\+|\\(\\+)?(?:[(). -]*[0-9]){8,15}[(). -]*)?")
    String phone,
    @Email
    @Size(max = 255)
    String contactEmail
) {
}
