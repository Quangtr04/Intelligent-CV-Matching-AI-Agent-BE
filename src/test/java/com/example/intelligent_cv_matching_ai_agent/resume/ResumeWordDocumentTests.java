package com.example.intelligent_cv_matching_ai_agent.resume;

import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeWordDocument;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumeWordDocumentService;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumeService;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeWordDocumentRepository;
import com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume.ResumeRepository;
import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume.ResumePreviewRequest;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.service.shared.resume.ResumeFileStorage;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.mock.web.MockMultipartFile;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResumeWordDocumentTests {

    @Test
    void fillsOnlyChosenSocialLinksIntoOneWordSlot() throws Exception {
        byte[] template = ResumeWordDocument.fromText("{{N}}\n{{socialLinks}}");
        assertEquals(List.of("fullName", "github", "linkedin"), ResumeWordDocument.templateFields(template));
        for (var links : List.of(
            Map.of("github", "github.com/minh"),
            Map.of("linkedin", "linkedin.com/in/minh"),
            Map.of("github", "github.com/minh", "linkedin", "linkedin.com/in/minh"),
            Map.<String, String>of()
        )) {
            byte[] filled = ResumeWordDocument.fill(template, Map.of("full_name", "Minh", "frontend_fields", links));
            try (var word = new XWPFDocument(new ByteArrayInputStream(filled))) {
                assertEquals(links.size(), word.getHyperlinks().length);
                assertEquals(links.size(), word.getAllPictures().size());
                assertFalse(word.getParagraphs().getLast().getText().contains("{{socialLinks}}"));
            }
        }
    }

    @Test
    void listsSkillsOnSeparateBulletedLinesInWordAndPowerPoint() throws Exception {
        var data = Map.<String, Object>of("skills", List.of(Map.of("name", "React"), Map.of("name", "SQL")));
        byte[] word = ResumeWordDocument.fill(ResumeWordDocument.fromText("• {{skills}}"), data);
        assertEquals(List.of("• React", "• SQL"), ResumeWordDocument.documentText(word).lines().toList());

        try (var source = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            var box = source.createSlide().createTextBox();
            box.setText("{{skills}}");
            box.getTextParagraphs().getFirst().setBullet(true);
            source.write(output);
            byte[] filled = ResumePowerPoint.fill(output.toByteArray(), data);
            try (var result = new XMLSlideShow(new ByteArrayInputStream(filled))) {
                var updated = (XSLFTextBox) result.getSlides().getFirst().getShapes().getFirst();
                assertTrue(updated.getTextParagraphs().getFirst().isBullet());
                assertEquals(List.of("React", "• SQL"), updated.getText().lines().toList());
            }
        }
    }

    @Test
    void fillsSelectedListFieldsWithoutAddingOtherColumns() throws Exception {
        String placeholders = "{{fullName}}\n{{skill2}}\n{{experience1Role}}\n{{projectsRole}}\n"
            + "{{certificationsIssuer}}\n{{languagesLevel}}";
        var data = Map.<String, Object>of(
            "full_name",
            "Alex Morgan",
            "skills",
            List.of("Java", "SQL"),
            "experience",
            List.of(Map.of("job_title", "Developer", "company_name", "Example Company")),
            "projects",
            List.of(Map.of("project_name", "Example Project", "role", "Maintainer")),
            "certifications",
            List.of(Map.of("name", "Example Certificate", "issuer", "Example Institute")),
            "frontend_fields",
            Map.of("languages", List.of(Map.of("name", "English", "level", "C1")))
        );
        var names =
            List.of("fullName", "skill2", "experience1Role", "projectsRole", "certificationsIssuer", "languagesLevel");
        var expected = List.of("Alex Morgan", "SQL", "Developer", "Maintainer", "Example Institute", "C1");
        byte[] word = ResumeWordDocument.fromText(placeholders);
        assertEquals(names, ResumeWordDocument.templateFields(word));
        assertEquals(expected, ResumeWordDocument.documentText(ResumeWordDocument.fill(word, data)).lines().toList());

        try (var source = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            var box = source.createSlide().createTextBox();
            box.setText(placeholders);
            source.write(output);
            byte[] filled = ResumePowerPoint.fill(output.toByteArray(), data);
            try (var result = new XMLSlideShow(new ByteArrayInputStream(filled))) {
                var updated = (XSLFTextBox) result.getSlides().getFirst().getShapes().getFirst();
                assertEquals(expected, updated.getText().lines().toList());
            }
        }
    }

    @Test
    void appliesTheSameSelectedColumnsToEveryEntryInOneList() throws Exception {
        String placeholder = "{{educationOrder71}}";
        var data = Map.<String, Object>of(
            "education",
            List.of(
                Map.of("school_name", "First University", "degree", "Hidden degree", "description", "First note"),
                Map.of("school_name", "Second University", "major", "Hidden major", "description", "Second note")
            )
        );
        var expected = List.of("First note", "First University", "Second note", "Second University");
        byte[] word = ResumeWordDocument.fromText(placeholder);
        assertEquals(List.of("educationOrder71"), ResumeWordDocument.templateFields(word));
        assertEquals(expected, ResumeWordDocument.documentText(ResumeWordDocument.fill(word, data)).lines().toList());
        byte[] legacy = ResumeWordDocument.fromText("{{educationList65}}");
        assertEquals(
            List.of("First University", "First note", "Second University", "Second note"),
            ResumeWordDocument.documentText(ResumeWordDocument.fill(legacy, data)).lines().toList()
        );
        try (var source = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            source.createSlide().createTextBox().setText(placeholder);
            source.write(output);
            byte[] slides = output.toByteArray();
            assertEquals(List.of("educationOrder71"), ResumePowerPoint.templateForm(slides).fields());
            try (var filled = new XMLSlideShow(new ByteArrayInputStream(ResumePowerPoint.fill(slides, data)))) {
                var frame = (XSLFTextBox) filled.getSlides().getFirst().getShapes().getFirst();
                assertEquals(expected, frame.getText().lines().toList());
            }
        }
    }

    @Test
    void preservesTypedCustomValuesPerListEntryAndSkipsInvalidChoices() throws Exception {
        String field = "educationSpec1ZX1234abcdN486f757273ZXabcd1234C4d6f6465Y52656d6f7465Y4f6e73697465";
        var data = ResumeData.normalize(
            Map.of(
                "education",
                List.of(
                    Map.of(
                        "school_name",
                        "First School",
                        "list_values",
                        Map.of("1234abcd", "24.5", "abcd1234", "Remote")
                    ),
                    Map.of("school_name", "Second School", "list_values", Map.of("1234abcd", "8", "abcd1234", "Other"))
                )
            )
        );
        String placeholder = "{{" + field + "}}";
        var expected = List.of("First School", "24.5", "Remote", "Second School", "8");
        byte[] word = ResumeWordDocument.fromText(placeholder);
        assertEquals(List.of(field), ResumeWordDocument.templateFields(word));
        assertEquals(expected, ResumeWordDocument.documentText(ResumeWordDocument.fill(word, data)).lines().toList());
        try (var source = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            source.createSlide().createTextBox().setText(placeholder);
            source.write(output);
            byte[] slides = output.toByteArray();
            assertEquals(List.of(field), ResumePowerPoint.templateForm(slides).fields());
            try (var filled = new XMLSlideShow(new ByteArrayInputStream(ResumePowerPoint.fill(slides, data)))) {
                var frame = (XSLFTextBox) filled.getSlides().getFirst().getShapes().getFirst();
                assertEquals(expected, frame.getText().lines().toList());
            }
        }
    }

    @Test
    void printsEachListFieldOnItsOwnLineExceptTheAdjacentDateRange() throws Exception {
        String placeholder = "{{experiencesOrder21456}}";
        var data = Map.<String, Object>of(
            "experience",
            List.of(
                Map.of(
                    "job_title",
                    "Developer",
                    "company_name",
                    "Example Company",
                    "start_date",
                    "2024-06-01",
                    "end_date",
                    "2024-08-01",
                    "description",
                    "Built an API"
                ),
                Map.of("job_title", "Analyst", "start_date", "2025-02-01", "description", "Reviewed data")
            )
        );
        var expected = List.of(
            "Developer",
            "Example Company",
            "06/2024 – 08/2024",
            "Built an API",
            "Analyst",
            "02/2025",
            "Reviewed data"
        );
        byte[] word = ResumeWordDocument.fromText(placeholder);
        assertEquals(expected, ResumeWordDocument.documentText(ResumeWordDocument.fill(word, data)).lines().toList());
        try (var source = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            source.createSlide().createTextBox().setText(placeholder);
            source.write(output);
            try (var filled =
                new XMLSlideShow(new ByteArrayInputStream(ResumePowerPoint.fill(output.toByteArray(), data)))) {
                var frame = (XSLFTextBox) filled.getSlides().getFirst().getShapes().getFirst();
                assertEquals(expected, frame.getText().lines().toList());
            }
        }
    }

    @Test
    void reopensTheEditedPowerPointInsteadOfRegeneratingItFromTheForm() throws Exception {
        UUID id = UUID.randomUUID();
        UUID template = UUID.randomUUID();
        byte[] document;
        try (var slides = new XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            slides.createSlide().createTextBox().setText("Direct edit");
            slides.write(output);
            document = output.toByteArray();
        }
        var resumes = mock(ResumeService.class);
        var documents = mock(ResumeWordDocumentRepository.class);
        var current = mock(CurrentUser.class);
        when(resumes.owned(id)).thenReturn(
            Map.of(
                "template_id",
                template,
                "structured_data",
                Map.of("frontend_fields", Map.of("powerPointFormTemplateId", template.toString()))
            )
        );
        when(documents.template(template)).thenReturn(Optional.of(document));
        when(documents.resume(id, template)).thenReturn(Optional.of(document));

        var service = new ResumeWordDocumentService(current, resumes, documents, null);
        assertSame(document, service.open(id, null));
        verify(resumes).requireSavedTemplateAccess(id);
        verify(documents).resume(id, template);
    }

    @Test
    void candidateWordPreviewsCheckAccessWithoutLockingTheTemplate() {
        UUID id = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        var templates = mock(ResumeRepository.class);
        var documents = mock(ResumeWordDocumentRepository.class);
        var current = mock(CurrentUser.class);
        when(current.id()).thenReturn(owner);
        when(templates.findResumeTemplateById(id))
            .thenReturn(Optional.of(Map.of("is_active", true, "allowed_tier_codes", List.of("FREE"))));
        when(documents.template(id)).thenReturn(Optional.of(ResumeWordDocument.fromText("{{fullName}}")));
        var resumes = new ResumeService(templates, current, null, null, null, mock(ResumeFileStorage.class));
        var word = new ResumeWordDocumentService(current, resumes, documents, null);
        var request = new ResumePreviewRequest("en", Map.of("full_name", "Alex Morgan"));
        assertEquals("Alex Morgan", ResumeWordDocument.documentText(word.preview(id, request)).strip());
        assertEquals("Alex Morgan", ResumeWordDocument.documentText(word.sampleTemplate(id, "en", false)).strip());
        assertEquals(List.of("fullName"), word.templateFields(id).fields());

        when(templates.findResumeTemplateById(id))
            .thenReturn(Optional.of(Map.of("is_active", true, "allowed_tier_codes", List.of("PRO"))));
        assertEquals(403, assertThrows(ApiException.class, () -> word.preview(id, request)).status());
        when(templates.findResumeTemplateById(id)).thenReturn(Optional.of(Map.of("is_active", false)));
        assertEquals(404, assertThrows(ApiException.class, () -> word.sampleTemplate(id, "en", false)).status());
        verify(templates, never()).getResumeTemplatesById(id);
    }

    @Test
    void usesTheSavedDocumentForBothThumbnailAudiences() throws Exception {
        UUID template = UUID.randomUUID();
        var original = new ByteArrayOutputStream();
        try (var document = new XWPFDocument()) {
            var cell = document.createTable(1, 1).getRow(0).getCell(0);
            cell.setWidth("2700");
            cell.getParagraphs().getFirst().createRun().setText("{{N}} · {{x1R}}");
            document.write(original);
        }
        var documents = mock(ResumeWordDocumentRepository.class);
        when(documents.template(template)).thenReturn(Optional.of(original.toByteArray()));
        var current = mock(CurrentUser.class);
        var service = new ResumeWordDocumentService(current, mock(ResumeService.class), documents, null);
        for (boolean staff : List.of(false, true)) {
            byte[] preview = service.sampleTemplate(template, "en", staff);
            try (var result = new XWPFDocument(new ByteArrayInputStream(preview))) {
                var cell = result.getTables().getFirst().getRow(0).getCell(0);
                assertEquals(2700, cell.getWidth());
                assertEquals("Alex Morgan · Senior Mechanical Engineer", cell.getText());
            }
        }
        verify(current).requireRole("CANDIDATE");
        verify(current).requireStaffOrOperationsRole();
    }

    @Test
    void writesDatesAsCvsDoAndDropsLabelsOfEmptyFields() {
        byte[] template = ResumeWordDocument.fromText(
            "{{fullName}}\nNgày sinh: {{dateOfBirth}}   |   Địa chỉ: {{address}}\n"
                + "Địa chỉ: {{address}}   |   Email: {{email}}\nĐịa chỉ: {{address}}\n{{experiences}}"
        );
        var data = Map.<String, Object>of(
            "full_name",
            "Minh",
            "dob",
            "2003-12-10",
            "email",
            "minh@example.com",
            "experience",
            List.of(
                Map.of("job_title", "Dev", "company_name", "ABC", "start_date", "2023-01-01", "end_date", "2024-12-01")
            )
        );
        assertEquals(
            List.of("Minh", "Ngày sinh: 10/12/2003", "Email: minh@example.com", "", "Dev", "ABC", "01/2023 – 12/2024"),
            ResumeWordDocument.documentText(ResumeWordDocument.fill(template, data)).lines().toList()
        );
    }

    @Test
    void fillsShortWordFieldsAndKeepsTheDateSeparator() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var document = new XWPFDocument()) {
            var cell = document.createTable(1, 1).getRow(0).getCell(0);
            cell.setWidth("2700");
            var line = cell.getParagraphs().getFirst();
            line.createRun().setText("{{N}}");
            line.createRun().addTab();
            var school = line.createRun();
            school.setBold(true);
            school.setText("{{u1S}}");
            line.createRun().setText(" {{u1T}} – {{u1E}}");
            document.write(bytes);
        }
        byte[] source = bytes.toByteArray();
        ResumeWordDocument.validateTemplate(source);
        var data = Map.<String, Object>of(
            "full_name",
            "Alex Morgan",
            "education",
            List.of(Map.of("school_name", "River University", "start_date", "2015", "end_date", "2019"))
        );
        try (var filled = new XWPFDocument(new ByteArrayInputStream(ResumeWordDocument.fill(source, data)))) {
            var cell = filled.getTables().getFirst().getRow(0).getCell(0);
            assertEquals(2700, cell.getWidth());
            var line = cell.getParagraphs().getFirst();
            assertEquals("Alex Morgan\tRiver University 2015 – 2019", line.getText());
            assertTrue(line.getRuns().get(2).isBold());
        }
    }

    @Test
    void fillsTheNameAcrossTwoOriginalWordParagraphs() {
        byte[] source = ResumeWordDocument.fromText("{{Na}}\n{{Nb}}");
        ResumeWordDocument.validateTemplate(source);
        var filled = ResumeWordDocument.fill(source, Map.of("full_name", "Alex Lee Morgan"));
        assertEquals(List.of("Alex Lee", "Morgan"), ResumeWordDocument.documentText(filled).lines().toList());
    }

    @Test
    void fillsFamilyAndGivenNamesIndependentlyInCvLanguageOrder() {
        byte[] source = ResumeWordDocument.fromText("{{Nf}}\n{{Ng}}");
        ResumeWordDocument.validateTemplate(source);
        assertEquals(List.of("fullName"), ResumeWordDocument.templateFields(source));
        assertEquals(
            List.of("Nguyễn", "Minh Anh"),
            ResumeWordDocument.documentText(
                ResumeWordDocument.fill(source, Map.of("full_name", "Nguyễn  Minh Anh", "language", "vi"))
            ).lines().toList()
        );
        assertEquals(
            List.of("Peterson", "Liam James"),
            ResumeWordDocument.documentText(
                ResumeWordDocument.fill(source, Map.of("full_name", "Liam James Peterson", "language", "en"))
            ).lines().toList()
        );
        byte[] onlyGivenName = ResumeWordDocument.fromText("{{Ng}}");
        ResumeWordDocument.validateTemplate(onlyGivenName);
        assertEquals(
            List.of("Liam"),
            ResumeWordDocument
                .documentText(ResumeWordDocument.fill(onlyGivenName, Map.of("full_name", "Liam", "language", "en")))
                .lines().toList()
        );
    }

    @Test
    void discoversAndFillsWordContentSlotsAndCustomFields() {
        byte[] source = ResumeWordDocument
            .fromText("{{N}}\n{{x2R}}\n{{x2H1}}\n{{x2H2}}\n{{k1}}\nGiải thưởng: {{custom:Giải thưởng}}");
        assertEquals(
            List.of(
                "fullName",
                "experience2Role",
                "experience2Highlight1",
                "experience2Highlight2",
                "skill1",
                "custom:Giải thưởng"
            ),
            ResumeWordDocument.templateFields(source)
        );
        var data = Map.<String, Object>of(
            "full_name",
            "Alex Morgan",
            "experience",
            List.of(Map.of(), Map.of("job_title", "Engineer", "highlights", List.of("Built a prototype"))),
            "skills",
            List.of(Map.of("name", "CAD"))
        );
        var supplied =
            Map.<String, Object>of("experience2Highlight2", "Led a team", "custom:Giải thưởng", "Innovation award");
        String templateId = "d6674f6b-62f5-40c7-ba65-71823b95bff9";
        var frontend = Map.of("powerPointFields", Map.of(templateId, supplied));
        var normalized = ResumeData.normalize(Map.of("frontend_fields", frontend));
        assertEquals(frontend, normalized.get("frontend_fields"));
        assertEquals(
            List.of(
                "Alex Morgan",
                "Engineer",
                "Built a prototype",
                "Led a team",
                "CAD",
                "Giải thưởng: Innovation award"
            ),
            ResumeWordDocument.documentText(ResumeWordDocument.fill(source, data, supplied)).lines().toList()
        );
    }

    @Test
    void fillsProfileLinksInsideTheOriginalWordTable() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var document = new XWPFDocument()) {
            var cell = document.createTable(1, 2).getRow(0).getCell(0);
            cell.setWidth("2700");
            var row = cell.getParagraphs().getFirst();
            row.createRun().setText("{{linkedin}} · {{github}} · {{website}}");
            document.write(bytes);
        }
        var data = Map.<String, Object>of(
            "frontend_fields",
            Map.of("linkedin", "linkedin.com/in/alex", "github", "github.com/alex", "website", "https://alex.example")
        );
        try (var filled =
            new XWPFDocument(new ByteArrayInputStream(ResumeWordDocument.fill(bytes.toByteArray(), data)))) {
            var cell = filled.getTables().getFirst().getRow(0).getCell(0);
            assertEquals(2700, cell.getWidth());
            assertEquals("linkedin.com/in/alex · github.com/alex · https://alex.example", cell.getText());
        }
    }

    @Test
    void fillsSplitRunsAndPreservesSurroundingTextAndFormatting() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var document = new XWPFDocument()) {
            var paragraph = document.createParagraph();
            paragraph.createRun().setText("Tên ");
            var field = paragraph.createRun();
            field.setBold(true);
            field.setText("{{full");
            paragraph.createRun().setText("Name}} / {{position}}");
            var section = document.createTable(1, 1).getRow(0).getCell(0).getParagraphs().getFirst();
            section.createRun().setText("{{experiences}}");
            document.write(bytes);
        }
        var data = Map.<String, Object>of(
            "full_name",
            "Nguyễn Văn An",
            "position",
            "Java Developer",
            "experience",
            List.of(Map.of("job_title", "Intern"), Map.of("job_title", "Engineer"))
        );

        try (var filled =
            new XWPFDocument(new ByteArrayInputStream(ResumeWordDocument.fill(bytes.toByteArray(), data)))) {
            var line = filled.getParagraphs().getFirst();
            assertEquals("Tên Nguyễn Văn An / Java Developer", line.getText());
            assertTrue(line.getRuns().get(1).isBold());
            assertEquals(
                "Intern\nEngineer",
                filled.getTables().getFirst().getRow(0).getCell(0).getParagraphs().getFirst().getText()
            );
        }
    }

    @Test
    void buildsEditableWordParagraphsFromExtractedPdfText() throws Exception {
        byte[] bytes = ResumeWordDocument.fromText("Nguyễn Văn An\n\nKinh nghiệm\nJava Developer");
        ResumeWordDocument.validate(bytes);
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            assertEquals(
                List.of("Nguyễn Văn An", "", "Kinh nghiệm", "Java Developer"),
                document.getParagraphs().stream().map(paragraph -> paragraph.getText()).toList()
            );
        }
    }

    @Test
    void convertsAnUploadedTextPdfIntoEditableWordWithoutAnExternalService() throws Exception {
        var original = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            var page = new PDPage();
            pdf.addPage(page);
            try (var stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700);
                stream.showText("Java developer");
                stream.endText();
            }
            pdf.save(original);
        }
        var service = new ResumeWordDocumentService(
            mock(CurrentUser.class),
            null,
            null,
            new ResumeFileExtractor(false, "", "eng")
        );
        byte[] converted = service
            .prepareTemplate(new MockMultipartFile("file", "cv.pdf", "application/pdf", original.toByteArray()), null);
        assertTrue(ResumeWordDocument.documentText(converted).contains("Java developer"));
    }
}
