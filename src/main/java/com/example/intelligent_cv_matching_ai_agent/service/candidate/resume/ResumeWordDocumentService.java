package com.example.intelligent_cv_matching_ai_agent.service.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePowerPointEditRequest;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeWordDocumentRepository;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePdfToWord;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeInput;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeWordDocument;
import java.util.Map;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

@Service
public class ResumeWordDocumentService {

    private final CurrentUser current;

    private final ResumeService resumes;

    private final ResumeWordDocumentRepository documents;

    private final ResumeFileExtractor extractor;

    public ResumeWordDocumentService(
        CurrentUser current,
        ResumeService resumes,
        ResumeWordDocumentRepository documents,
        ResumeFileExtractor extractor) {
        this.current = current;
        this.resumes = resumes;
        this.documents = documents;
        this.extractor = extractor;
    }

    public byte[] prepareTemplate(
        MultipartFile file,
        String format) {
        current.requireStaffOrOperationsRole();
        var source = extractor.extract(file);
        if (ResumeWordDocument.MIME.equals(source.mimeType())) {
            ResumeWordDocument.validate(source.bytes());
            return source.bytes();
        }
        if (ResumePowerPoint.MIME.equals(source.mimeType())) {
            return source.bytes();
        }
        if ("application/pdf".equals(source.mimeType())) {
            return convertPdf(source.bytes(), format);
        }
        throw ApiException.badRequest("Editable templates accept DOCX, PPTX and PDF files");
    }

    public byte[] templateSource(
        UUID id) {
        current.requireStaffOrOperationsRole();
        return documents.template(id).orElseThrow(() -> ApiException.notFound("Word template not found"));
    }

    public ResumePowerPoint.TemplateForm templateFields(
        UUID id) {
        current.requireRole("CANDIDATE");
        resumes.requireAllowedTemplate(id);
        var source = documents.template(id);
        if (source.isEmpty() || !isPowerPoint(source.get())) {
            return new ResumePowerPoint.TemplateForm("docx", List.of(), 0);
        }
        return ResumePowerPoint.templateForm(source.get());
    }

    @Transactional(readOnly = true)
    public byte[] preview(
        UUID template,
        ResumePreviewRequest request) {
        current.requireRole("CANDIDATE");
        resumes.requireAllowedTemplate(template);
        byte[] source =
            documents.template(template).orElseThrow(() -> ApiException.notFound("Word template not found"));
        return fill(
            source,
            ResumeData.normalize(request.structuredData() == null ? Map.of() : request.structuredData()),
            template
        );
    }

    @Transactional(readOnly = true)
    public byte[] open(
        UUID id,
        String format) {
        current.requireRole("CANDIDATE");
        var resume = resumes.owned(id);
        UUID template = ResumeInput.optionalUuid(resume.get("template_id"));
        if (template != null) {
            resumes.requireSavedTemplateAccess(id);
        }
        UUID documentTemplate = template != null && documents.template(template).isPresent() ? template : null;
        var presentation = object(object(resume.get("structured_data")).get("frontend_fields"));
        if (documentTemplate != null
            && documentTemplate.toString().equals(presentation.get("powerPointFormTemplateId"))) {
            return initialDocument(resume, template);
        }
        var saved = documents.resume(id, documentTemplate);
        String original = text(resume.get("original_file_url"));
        if (format != null && "UPLOAD".equals(resume.get("source")) && original.endsWith(".pdf")) {
            if (saved.isPresent() && isPowerPoint(saved.get()) == powerPointFormat(format)) {
                return saved.get();
            }
            return convertPdf(resumes.readStoredFile(original), format);
        }
        return saved.orElseGet(() -> initialDocument(resume, template));
    }

    private byte[] initialDocument(
        Map<String, Object> resume,
        UUID template) {
        if (template != null) {
            var source = documents.template(template);
            if (source.isPresent()) {
                return fill(source.get(), object(resume.get("structured_data")), template);
            }
        }
        if ("UPLOAD".equals(resume.get("source"))) {
            String original = text(resume.get("original_file_url"));
            if (original.endsWith(".docx")) {
                byte[] bytes = resumes.readStoredFile(original);
                ResumeWordDocument.validate(bytes);
                return bytes;
            }
            if (original.endsWith(".pdf")) {
                return ResumePdfToWord.convert(resumes.readStoredFile(original));
            }
            if (original.endsWith(".pptx")) {
                byte[] bytes = resumes.readStoredFile(original);
                ResumePowerPoint.text(bytes);
                return bytes;
            }
        }
        throw ApiException.notFound("This CV does not have an editable Word document");
    }

    @Transactional(readOnly = true)
    public Map<String, Object> review(
        UUID id) {
        byte[] content = open(id, null);
        return resumes.wordReview(
            id,
            isPowerPoint(content) ? ResumePowerPoint.text(content) : ResumeWordDocument.documentText(content)
        );
    }

    @Transactional
    public void save(
        UUID id,
        MultipartFile file) {
        current.requireRole("CANDIDATE");
        var resume = resumes.owned(id);
        UUID template = ResumeInput.optionalUuid(resume.get("template_id"));
        if (template != null) {
            resumes.requireSavedTemplateAccess(id);
        }
        UUID documentTemplate = template != null && documents.template(template).isPresent() ? template : null;
        if (!"UPLOAD".equals(resume.get("source")) && documentTemplate == null) {
            throw ApiException.notFound("This CV does not have an editable Word document");
        }
        var source = extractor.extract(file);
        String original = text(resume.get("original_file_url"));
        boolean powerpoint = ResumePowerPoint.MIME.equals(source.mimeType());
        if (!powerpoint && !ResumeWordDocument.MIME.equals(source.mimeType())) {
            throw ApiException.badRequest("Upload a DOCX or PPTX document");
        }
        if (documentTemplate != null) {
            if (documents.template(documentTemplate).map(ResumeWordDocumentService::isPowerPoint)
                .orElse(false) != powerpoint) {
                throw ApiException.badRequest("Keep the editable format of the selected template");
            }
        } else if ((original.endsWith(".pptx") && !powerpoint) || (original.endsWith(".docx") && powerpoint)) {
            throw ApiException.badRequest("Keep the format of the uploaded document");
        }
        if (!powerpoint) {
            ResumeWordDocument.validate(source.bytes());
        }
        documents.save(id, documentTemplate, source.bytes());
    }

    public List<List<List<String>>> inspectPowerPoint(
        MultipartFile file) {
        current.id();
        return ResumePowerPoint.inspect(powerPointBytes(file));
    }

    public byte[] editPowerPoint(
        MultipartFile file,
        ResumePowerPointEditRequest edits) {
        current.id();
        return ResumePowerPoint.edit(
            powerPointBytes(file),
            edits.text(),
            edits.additions(),
            edits.moves() == null ? List.of() : edits.moves(),
            edits.insertion()
        );
    }

    public ResumePowerPoint.SlidePreview previewPowerPoint(
        MultipartFile file,
        int slide,
        boolean frameEditor) {
        current.id();
        return ResumePowerPoint.preview(powerPointBytes(file), slide, frameEditor);
    }

    private byte[] powerPointBytes(
        MultipartFile file) {
        var source = extractor.extract(file);
        if (!ResumePowerPoint.MIME.equals(source.mimeType())) {
            throw ApiException.badRequest("Upload a PPTX document");
        }
        return source.bytes();
    }

    public static boolean isPowerPoint(
        byte[] bytes) {
        try {
            return ResumePowerPoint.MIME.equals(ResumeFileExtractor.documentMime(bytes));
        } catch (IOException error) {
            throw ApiException.badRequest("Invalid editable document");
        }
    }

    private static byte[] fill(
        byte[] source,
        Map<String, Object> structured,
        UUID template) {
        var custom =
            object(object(object(structured.get("frontend_fields")).get("powerPointFields")).get(template.toString()));
        return isPowerPoint(source)
            ? ResumePowerPoint.fill(source, structured, custom)
            : ResumeWordDocument.fill(source, structured);
    }

    private static byte[] convertPdf(
        byte[] bytes,
        String format) {
        return powerPointFormat(format) ? ResumePowerPoint.fromPdf(bytes) : ResumePdfToWord.convert(bytes);
    }

    private static boolean powerPointFormat(
        String format) {
        if (format == null || "docx".equals(format)) {
            return false;
        }
        if ("pptx".equals(format)) {
            return true;
        }
        throw ApiException.badRequest("Choose DOCX or PPTX");
    }
}
