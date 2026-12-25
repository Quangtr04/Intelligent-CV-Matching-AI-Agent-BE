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
import java.util.LinkedHashMap;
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

    @Transactional(readOnly = true)
    public byte[] sampleTemplate(
        UUID template,
        String requestedLanguage,
        boolean staffPreview) {
        if (staffPreview) {
            current.requireStaffOrOperationsRole();
        } else if (current.hasStaffOrOperationsRole()) {
            resumes.activeTemplate(template);
        } else {
            current.requireRole("CANDIDATE");
            resumes.requireTemplatePreviewAccess(template);
        }
        String language = ResumeInput.language(requestedLanguage);
        byte[] source =
            documents.template(template).orElseThrow(() -> ApiException.notFound("Word template not found"));
        return fill(source, sampleData(language), template, language);
    }

    private static Map<String, Object> sampleData(
        String language) {
        boolean vi = "vi".equals(language);
        return Map.ofEntries(
            Map.entry("full_name", vi ? "Nguyễn Minh An" : "Alex Morgan"),
            Map.entry("position", vi ? "Kỹ sư cơ khí" : "Mechanical Engineer"),
            Map.entry("email", "alex@example.com"),
            Map.entry("phone", vi ? "0912 345 678" : "(206) 555-0123"),
            Map.entry("location", vi ? "TP. Hồ Chí Minh" : "Seattle, WA"),
            Map.entry(
                "summary",
                vi
                    ? "Kỹ sư có kinh nghiệm thiết kế và phát triển sản phẩm."
                    : "Engineer with experience in product design and development."
            ),
            Map.entry(
                "frontend_fields",
                Map.of(
                    "dob",
                    "1998-08-15",
                    "linkedin",
                    "linkedin.com/in/alex-morgan",
                    "github",
                    "github.com/alex-morgan",
                    "website",
                    "alex.example.com"
                )
            ),
            Map.entry(
                "experience",
                List.of(
                    Map.of(
                        "job_title",
                        vi ? "Kỹ sư cơ khí cao cấp" : "Senior Mechanical Engineer",
                        "company_name",
                        "AeroTech",
                        "location",
                        vi ? "TP. Hồ Chí Minh" : "Seattle, WA",
                        "display_start_date",
                        "2023",
                        "is_current",
                        true,
                        "highlights",
                        List.of(
                            vi ? "Thiết kế mô-đun cho dây chuyền sản xuất." : "Designed modular production equipment.",
                            vi ? "Cải tiến quy trình kiểm thử thiết bị." : "Improved equipment testing procedures.",
                            vi ? "Phối hợp với nhà cung cấp vật liệu." : "Worked with materials suppliers."
                        )
                    ),
                    Map.of(
                        "job_title",
                        vi ? "Kỹ sư thiết kế" : "Design Engineer",
                        "company_name",
                        "GreenMotion",
                        "location",
                        vi ? "Đà Nẵng" : "Portland, OR",
                        "display_start_date",
                        "2020",
                        "display_end_date",
                        "2023",
                        "highlights",
                        List.of(
                            vi ? "Xây dựng bản vẽ và mô hình 3D." : "Created technical drawings and 3D models.",
                            vi ? "Tự động hóa bước tổng hợp dữ liệu." : "Automated the data collection process.",
                            vi ? "Trình bày tiến độ phát triển sản phẩm." : "Presented product development progress."
                        )
                    ),
                    Map.of(
                        "job_title",
                        vi ? "Thực tập kỹ thuật" : "Engineering Intern",
                        "company_name",
                        "Pacific Energy",
                        "location",
                        vi ? "TP. Hồ Chí Minh" : "Seattle, WA",
                        "display_start_date",
                        "2019",
                        "display_end_date",
                        "2020",
                        "highlights",
                        List.of(
                            vi ? "Hỗ trợ thiết kế hệ thống cơ khí." : "Supported mechanical systems design.",
                            vi ? "Chuẩn bị tài liệu kỹ thuật." : "Prepared technical documentation.",
                            vi ? "Cập nhật mô hình CAD." : "Updated CAD models."
                        )
                    )
                )
            ),
            Map.entry(
                "education",
                List.of(
                    Map.of(
                        "school_name",
                        vi ? "Đại học Bách Khoa" : "University of Washington",
                        "degree",
                        vi ? "Kỹ sư" : "B.Eng.",
                        "major",
                        vi ? "Kỹ thuật cơ khí" : "Mechanical Engineering",
                        "display_start_date",
                        "2015",
                        "display_end_date",
                        "2019"
                    )
                )
            ),
            Map.entry("skills", List.of("AutoCAD", "MATLAB", "SolidWorks", "Prototyping", "FEA", "CFD", "Excel", "CAD"))
        );
    }

    public ResumePowerPoint.TemplateForm templateFields(
        UUID id) {
        current.requireRole("CANDIDATE");
        resumes.requireTemplatePreviewAccess(id);
        var source = documents.template(id);
        if (source.isEmpty()) {
            return new ResumePowerPoint.TemplateForm("docx", List.of(), 0);
        }
        return isPowerPoint(source.get())
            ? ResumePowerPoint.templateForm(source.get())
            : new ResumePowerPoint.TemplateForm("docx", ResumeWordDocument.templateFields(source.get()), 0);
    }

    @Transactional(readOnly = true)
    public byte[] preview(
        UUID template,
        ResumePreviewRequest request) {
        current.requireRole("CANDIDATE");
        resumes.requireTemplatePreviewAccess(template);
        byte[] source =
            documents.template(template).orElseThrow(() -> ApiException.notFound("Word template not found"));
        return fill(
            source,
            ResumeData.normalize(request.structuredData() == null ? Map.of() : request.structuredData()),
            template,
            request.language()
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
                return fill(
                    source.get(),
                    object(resume.get("structured_data")),
                    template,
                    text(resume.get("language"))
                );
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
        UUID template,
        String language) {
        var custom =
            object(object(object(structured.get("frontend_fields")).get("powerPointFields")).get(template.toString()));
        var display = ResumeData.withSkillGroupLabels(structured, "en".equals(language));
        if (isPowerPoint(source)) {
            return ResumePowerPoint.fill(source, display, custom);
        }
        var wordData = new LinkedHashMap<>(display);
        if (language != null && !language.isBlank()) {
            wordData.put("language", language);
        }
        return ResumeWordDocument.fill(source, wordData, custom);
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
