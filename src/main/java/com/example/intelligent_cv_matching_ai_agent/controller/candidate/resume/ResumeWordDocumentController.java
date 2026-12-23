package com.example.intelligent_cv_matching_ai_agent.controller.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePowerPointEditRequest;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumeWordDocumentService;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeWordDocument;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint;
import jakarta.validation.Valid;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class ResumeWordDocumentController {

    private final ResumeWordDocumentService service;

    public ResumeWordDocumentController(
        ResumeWordDocumentService service) {
        this.service = service;
    }

    @PostMapping(
        value = {"/admin/resume-templates/word-source", "/staff/resume-templates/word-source"},
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<byte[]> prepareTemplate(
        @RequestPart("file")
        MultipartFile file,
        @RequestParam(required = false)
        String format) {
        return word(service.prepareTemplate(file, format));
    }

    @GetMapping({"/admin/resume-templates/{id}/word-source", "/staff/resume-templates/{id}/word-source"})
    public ResponseEntity<byte[]> templateSource(
        @PathVariable
        UUID id) {
        return word(service.templateSource(id));
    }

    @PostMapping("/resumes/templates/{id}/word-preview")
    public ResponseEntity<byte[]> preview(
        @PathVariable
        UUID id,
        @Valid
        @RequestBody
        ResumePreviewRequest request) {
        return word(service.preview(id, request));
    }

    @GetMapping("/resumes/templates/{id}/document-sample")
    public ResponseEntity<byte[]> documentSample(
        @PathVariable
        UUID id,
        @RequestParam(required = false)
        String language) {
        return word(service.sampleTemplate(id, language, false));
    }

    @GetMapping({"/admin/resume-templates/{id}/document-sample", "/staff/resume-templates/{id}/document-sample"})
    public ResponseEntity<byte[]> adminDocumentSample(
        @PathVariable
        UUID id,
        @RequestParam(required = false)
        String language) {
        return word(service.sampleTemplate(id, language, true));
    }

    @GetMapping("/resumes/templates/{id}/document-fields")
    public ResumePowerPoint.TemplateForm templateFields(
        @PathVariable
        UUID id) {
        return service.templateFields(id);
    }

    @GetMapping("/resumes/{id}/word")
    public ResponseEntity<byte[]> open(
        @PathVariable
        UUID id,
        @RequestParam(required = false)
        String format) {
        return word(service.open(id, format));
    }

    @PostMapping(value = "/resumes/powerpoint/inspect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public List<List<List<String>>> inspectPowerPoint(
        @RequestPart("file")
        MultipartFile file) {
        return service.inspectPowerPoint(file);
    }

    @PostMapping(value = "/resumes/powerpoint/edit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> editPowerPoint(
        @RequestPart("file")
        MultipartFile file,
        @RequestPart("edits")
        ResumePowerPointEditRequest edits) {
        return word(service.editPowerPoint(file, edits));
    }

    @PostMapping(value = "/resumes/powerpoint/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResumePowerPoint.SlidePreview previewPowerPoint(
        @RequestPart("file")
        MultipartFile file,
        @RequestParam
        int slide,
        @RequestParam(defaultValue = "false")
        boolean frameEditor) {
        return service.previewPowerPoint(file, slide, frameEditor);
    }

    @GetMapping("/resumes/{id}/word-review")
    public Map<String, Object> review(
        @PathVariable
        UUID id) {
        return service.review(id);
    }

    @PutMapping(value = "/resumes/{id}/word", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(
        @PathVariable
        UUID id,
        @RequestPart("file")
        MultipartFile file) {
        service.save(id, file);
    }

    private static ResponseEntity<byte[]> word(
        byte[] content) {
        String mime = ResumeWordDocumentService.isPowerPoint(content) ? ResumePowerPoint.MIME : ResumeWordDocument.MIME;
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime)).cacheControl(CacheControl.noStore())
            .body(content);
    }
}
