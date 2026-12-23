package com.example.intelligent_cv_matching_ai_agent.controller.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumeWriteRequest;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumeGenerationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/resumes/generation")
public class ResumeGenerationController {

    private final ResumeGenerationService service;

    public ResumeGenerationController(
        ResumeGenerationService service) {
        this.service = service;
    }

    public record SourceRequest(
        UUID jobId,
        @Size(max = 30000)
        String jdText,
        @Pattern(regexp = "vi|en")
        String language
    ) {
    }

    public record TemplateSelection(
        @NotNull
        UUID templateId
    ) {
    }

    public record PrepareRequest(
        UUID jobId,
        @Size(max = 30000)
        String jdText,
        @Pattern(regexp = "vi|en")
        String language,
        @Size(max = 150)
        String position,
        @Size(max = 100)
        String careerCategory
    ) {
    }

    @PostMapping(value = "/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> extract(
        @RequestPart
        MultipartFile file) {
        return service.extract(file);
    }

    @PostMapping
    public Map<String, Object> start(
        @Valid
        @RequestBody
        SourceRequest request) {
        return service.start(request.jobId(), request.jdText(), request.language());
    }

    @GetMapping("/{id}")
    public Map<String, Object> view(
        @PathVariable
        UUID id) {
        return service.view(id);
    }

    @PostMapping("/prepare")
    public Map<String, Object> prepare(
        @Valid
        @RequestBody
        PrepareRequest request) {
        return service.prepare(
            request.jobId(),
            request.jdText(),
            request.language(),
            request.position(),
            request.careerCategory()
        );
    }

    @GetMapping("/template-recommendations")
    public Object templateRecommendations(
        @RequestParam
        UUID jobId) {
        return service.recommendationsForJob(jobId);
    }

    @PutMapping("/{id}/template")
    public Map<String, Object> select(
        @PathVariable
        UUID id,
        @Valid
        @RequestBody
        TemplateSelection request) {
        return service.select(id, request.templateId());
    }

    @GetMapping("/{id}/candidate")
    public Map<String, Object> candidate(
        @PathVariable
        UUID id) {
        return service.candidate(id);
    }

    @PostMapping("/{id}/generate")
    public Map<String, Object> generate(
        @PathVariable
        UUID id,
        @Valid
        @RequestBody
        ResumeWriteRequest request) {
        return service.generate(id, request.toInputMap());
    }
}
