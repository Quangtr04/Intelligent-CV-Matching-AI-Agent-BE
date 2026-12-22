package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplatePdfLayout;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplatePdfLayout.Line;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplatePdfLayout.Page;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplatePdfLayout.Run;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTabJc;

public final class ResumePdfToWord {

    private static final int MAX_PAGES = 10;

    private static final Pattern POINT_SIZE = Pattern.compile("font-size:([0-9.]+)pt;");

    private static final Pattern COLOR = Pattern.compile("color:#([0-9a-f]{6});");

    private ResumePdfToWord() {
    }

    public static byte[] convert(
        byte[] source) {
        if (!PdfSignature.isValid(source) || source.length > ResumeFileExtractor.MAX_BYTES) {
            throw ApiException.badRequest("Invalid PDF document");
        }
        try (var pdf = Loader.loadPDF(source);
            var word = new XWPFDocument();
            var output = new ByteArrayOutputStream()) {
            int pages = pdf.getNumberOfPages();
            if (pages < 1 || pages > MAX_PAGES) {
                throw ApiException.badRequest("PDF to Word conversion supports 1 to 10 pages");
            }
            int lineCount = 0;
            for (int index = 0; index < pages; index++) {
                Page page = ResumeTemplatePdfLayout.readTextLayout(pdf, index);
                lineCount += page.lines().size();
                if (lineCount > 6000) {
                    throw new ApiException(413, "Document has too many lines for Word conversion");
                }
                writePage(word, page);
                CTSectPr section;
                if (index + 1 == pages) {
                    section = word.getDocument().getBody().addNewSectPr();
                } else {
                    var sectionBreak = word.createParagraph();
                    sectionBreak.setSpacingAfter(0);
                    sectionBreak.setSpacingBetween(1, LineSpacingRule.EXACT);
                    section = sectionBreak.getCTP().getPPr().addNewSectPr();
                }
                setPageSize(section, page);
            }
            if (lineCount == 0) {
                throw new ApiException(422, "No editable text was found. Use a text-based PDF.");
            }
            word.write(output);
            return output.toByteArray();
        } catch (IOException error) {
            throw ApiException.badRequest("Could not convert PDF to Word. Use a valid, unencrypted PDF.");
        }
    }

    private static void writePage(
        XWPFDocument document,
        Page page) {
        var row = new ArrayList<Line>();
        double previousBottom = 0;
        double rowBaseline = 0;
        for (Line line : page.lines().stream().sorted(Comparator.comparingDouble(ResumePdfToWord::baseline)).toList()) {
            double baseline = baseline(line);
            if (!row.isEmpty() && baseline - rowBaseline > 2) {
                previousBottom = writeRow(document.createParagraph(), row, previousBottom);
                row.clear();
            }
            if (row.isEmpty()) {
                rowBaseline = baseline;
            }
            row.add(line);
        }
        if (!row.isEmpty()) {
            writeRow(document.createParagraph(), row, previousBottom);
        } else {
            document.createParagraph();
        }
    }

    private static double baseline(
        Line line) {
        return line.top() + line.height() * .84;
    }

    private static double writeRow(
        XWPFParagraph paragraph,
        List<Line> row,
        double previousBottom) {
        row.sort(Comparator.comparingDouble(Line::left));
        double top = row.stream().mapToDouble(Line::top).min().orElse(0);
        double height = row.stream().mapToDouble(Line::height).max().orElse(12) * 1.15;
        paragraph.setSpacingBefore(twips(top - previousBottom));
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(height, LineSpacingRule.EXACT);
        paragraph.setIndentationLeft(twips(row.getFirst().left()));
        if (row.size() > 1) {
            var tabs = paragraph.getCTP().getPPr().addNewTabs();
            for (Line line : row.subList(1, row.size())) {
                var tab = tabs.addNewTab();
                tab.setVal(STTabJc.LEFT);
                tab.setPos(BigInteger.valueOf(twips(line.left())));
            }
        }
        for (Line line : row) {
            if (line != row.getFirst()) {
                paragraph.createRun().addTab();
            }
            for (Run styledText : line.runs()) {
                writeRun(paragraph, styledText);
            }
        }
        return Math.max(previousBottom, top) + height;
    }

    private static void writeRun(
        XWPFParagraph paragraph,
        Run styledText) {
        var run = paragraph.createRun();
        String style = styledText.style();
        run.setText(styledText.text());
        run.setBold(style.contains("font-weight:700;"));
        run.setItalic(style.contains("font-style:italic;"));
        String family = style.startsWith("font-family:monospace;")
            ? "Courier New"
            : style.startsWith("font-family:'Times New Roman'") ? "Times New Roman" : "Arial";
        run.setFontFamily(family);
        var size = POINT_SIZE.matcher(style);
        if (size.find()) {
            run.setFontSize(Math.clamp(Double.parseDouble(size.group(1)), 1, 1638));
        }
        var color = COLOR.matcher(style);
        if (color.find()) {
            String hex = color.group(1);
            // The PDF's artwork is absent in Word, so keep light text readable on white.
            int rgb = Integer.parseInt(hex, 16);
            if ((rgb >> 16) < 190 || ((rgb >> 8) & 255) < 190 || (rgb & 255) < 190) {
                run.setColor(hex);
            }
        }
    }

    private static void setPageSize(
        CTSectPr section,
        Page page) {
        var size = section.addNewPgSz();
        size.setW(twips(page.width()));
        size.setH(twips(page.height()));
        var margin = section.addNewPgMar();
        margin.setTop(0);
        margin.setBottom(0);
        margin.setLeft(0);
        margin.setRight(0);
        margin.setHeader(0);
        margin.setFooter(0);
        margin.setGutter(0);
    }

    private static int twips(
        double points) {
        return (int) Math.round(Math.max(0, points) * 20);
    }
}
