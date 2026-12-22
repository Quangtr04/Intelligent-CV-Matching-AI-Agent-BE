package com.example.intelligent_cv_matching_ai_agent.resume;

import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeWordDocument;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeFileExtractor;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumeWordDocumentService;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.mock.web.MockMultipartFile;
import static org.mockito.Mockito.mock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResumeWordDocumentTests {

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
