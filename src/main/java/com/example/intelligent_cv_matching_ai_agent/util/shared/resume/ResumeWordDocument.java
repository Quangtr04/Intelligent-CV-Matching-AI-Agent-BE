package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.xml.namespace.QName;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class ResumeWordDocument {

    public static final String MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final Pattern FIELD = Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9]*)\\s*}}");

    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private ResumeWordDocument() {
    }

    public static void validate(
        byte[] bytes) {
        try (var document = open(bytes)) {
            if (document.getBodyElements().isEmpty()) {
                throw ApiException.badRequest("DOCX has no editable content");
            }
        } catch (IOException error) {
            throw ApiException.badRequest("Invalid DOCX document");
        }
    }

    public static void validateTemplate(
        byte[] bytes) {
        if (FIELD.matcher(documentText(bytes)).results().noneMatch(match -> "fullName".equals(match.group(1)))) {
            throw ApiException.badRequest("Add the {{fullName}} field to the Word template before saving");
        }
    }

    public static String documentText(
        byte[] source) {
        try (var doc = open(source); var text = new org.apache.poi.xwpf.extractor.XWPFWordExtractor(doc)) {
            String value = text.getText();
            if (value.length() > 200_000)
                throw ApiException.badRequest("CV text exceeds 200,000 characters");
            return value;
        } catch (IOException error) {
            throw ApiException.badRequest("Could not read the DOCX document");
        }
    }

    public static byte[] fromText(
        String content) {
        if (content.isBlank()) {
            throw new ApiException(422, "No editable text was found. Use a text-based PDF or enable local OCR.");
        }
        var lines = content.lines().limit(6001).toList();
        if (lines.size() > 6000)
            throw new ApiException(413, "Document has too many lines for Word conversion");
        try (var doc = new XWPFDocument()) {
            for (String line : lines) {
                doc.createParagraph().createRun().setText(line);
            }
            return write(doc);
        } catch (IOException error) {
            throw new ApiException(500, "Could not create a DOCX document");
        }
    }

    public static byte[] fill(
        byte[] source,
        Map<String, Object> data) {
        try (var doc = open(source)) {
            var fields = fieldsFor(data);
            fillBody(doc, fields);
            doc.getHeaderList().forEach(header -> fillBody(header, fields));
            doc.getFooterList().forEach(footer -> fillBody(footer, fields));
            return write(doc);
        } catch (IOException error) {
            throw ApiException.badRequest("Could not fill the DOCX template");
        }
    }

    private static XWPFDocument open(
        byte[] bytes) {
        if (bytes.length == 0 || bytes.length > ResumeFileExtractor.MAX_BYTES) {
            throw new ApiException(413, "Word document must be between 1 byte and 10 MB");
        }
        XWPFDocument document = null;
        try {
            document = new XWPFDocument(new ByteArrayInputStream(bytes));
            for (var part : document.getPackage().getParts()) {
                String type = part.getContentType();
                if (type.contains("macroEnabled") || type.contains("vbaProject")
                    || part.getPartName().getName().startsWith("/word/embeddings/")) {
                    throw ApiException.badRequest("DOCX macros and embedded objects are not accepted");
                }
                if (!part.isRelationshipPart()) {
                    for (var relationship : part.getRelationships()) {
                        if (relationship.getTargetMode() == TargetMode.EXTERNAL
                            && !relationship.getRelationshipType().endsWith("/hyperlink")) {
                            throw ApiException.badRequest("DOCX contains a linked external resource");
                        }
                    }
                }
            }
            return document;
        } catch (Exception error) {
            if (document != null) {
                try {
                    document.close();
                } catch (IOException ignored) {
                    // Preserve the validation error.
                }
            }
            if (error instanceof ApiException failure) {
                throw failure;
            }
            throw ApiException.badRequest("Invalid DOCX document");
        }
    }

    private static byte[] write(
        XWPFDocument doc)
        throws IOException {
        var out = new ByteArrayOutputStream();
        doc.write(out);
        if (out.size() > ResumeFileExtractor.MAX_BYTES) {
            throw new ApiException(413, "Word document exceeds 10 MB");
        }
        return out.toByteArray();
    }

    static Map<String, String> fieldsFor(
        Map<String, Object> data) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("fullName", text(data.get("full_name")));
        fields.put("position", text(data.get("position")));
        fields.put("email", text(data.get("email")));
        fields.put("phone", text(data.get("phone")));
        fields.put("address", text(data.get("location")));
        var presentation = object(data.get("frontend_fields"));
        fields.put("github", text(presentation.get("github")));
        fields.put("linkedin", text(presentation.get("linkedin")));
        fields.put("website", text(presentation.get("website")));
        String birthDate = text(data.get("dob"));
        fields
            .put("dateOfBirth", birthDate.isBlank() ? text(object(data.get("frontend_fields")).get("dob")) : birthDate);
        fields.put("professionalSummary", text(data.get("summary")));
        fields.put(
            "skills",
            String.join(
                ", ",
                array(data.get("skills")).stream()
                    .map(item -> item instanceof String value ? value : text(object(item).get("name")))
                    .filter(name -> !name.isBlank()).toList()
            )
        );
        fields.put(
            "experiences",
            section(data, "experience", "job_title", "company_name", "start_date", "end_date", "description")
        );
        fields.put("education", section(data, "education", "school_name", "degree", "major", "description"));
        fields.put("projects", section(data, "projects", "project_name", "role", "description"));
        fields.put("certifications", section(data, "certifications", "name", "issuer", "display_date"));
        fields.put("languages", section(object(data.get("frontend_fields")), "languages", "name", "level"));
        addIndexedFields(fields, data);
        return fields;
    }

    private static void addIndexedFields(
        Map<String, String> fields,
        Map<String, Object> data) {
        var experiences = array(data.get("experience"));
        var education = array(data.get("education"));
        for (int index = 0; index < 10; index++) {
            String experienceKey = "experience" + (index + 1);
            var experience = index < experiences.size() ? object(experiences.get(index)) : Map.<String, Object>of();
            fields.put(experienceKey + "Company", text(experience.get("company_name")));
            fields.put(experienceKey + "Role", text(experience.get("job_title")));
            fields.put(experienceKey + "Location", text(experience.get("location")));
            fields.put(experienceKey + "StartDate", displayDate(experience, "start_date"));
            String end = displayDate(experience, "end_date");
            if (end.isBlank() && Boolean.TRUE.equals(experience.get("is_current"))) {
                end = "en".equals(data.get("language")) ? "Present" : "Hiện tại";
            }
            fields.put(experienceKey + "EndDate", end);
            fields.put(experienceKey + "Description", text(experience.get("description")));
            fields.put(
                experienceKey + "Highlights",
                String.join(
                    "\n",
                    array(experience.get("highlights")).stream().map(item -> text(item)).filter(item -> !item.isBlank())
                        .toList()
                )
            );

            String educationKey = "education" + (index + 1);
            var study = index < education.size() ? object(education.get(index)) : Map.<String, Object>of();
            fields.put(educationKey + "School", text(study.get("school_name")));
            fields.put(educationKey + "Degree", text(study.get("degree")));
            fields.put(educationKey + "Major", text(study.get("major")));
            fields.put(educationKey + "StartDate", displayDate(study, "start_date"));
            fields.put(educationKey + "EndDate", displayDate(study, "end_date"));
            fields.put(educationKey + "Gpa", text(study.get("gpa")));
            fields.put(educationKey + "Description", text(study.get("description")));
            fields.put(
                educationKey + "Highlights",
                String.join(
                    "\n",
                    array(study.get("highlights")).stream().map(item -> text(item)).filter(item -> !item.isBlank())
                        .toList()
                )
            );
        }
    }

    private static String displayDate(
        Map<String, Object> row,
        String key) {
        String display = text(row.get("display_" + key));
        if (!display.isBlank()) {
            return display;
        }
        String date = text(row.get(key));
        return date.matches("\\d{4}-\\d{2}-\\d{2}") ? date.substring(5, 7) + "/" + date.substring(0, 4) : date;
    }

    private static String section(
        Map<String, Object> data,
        String name,
        String... keys) {
        var lines = new ArrayList<String>();
        for (Object item : array(data.get(name))) {
            Map<String, Object> row = object(item);
            var values = new ArrayList<String>();
            for (String key : keys) {
                String value = text(row.get(key));
                if (!value.isBlank()) {
                    values.add(value);
                }
            }
            if (!values.isEmpty()) {
                lines.add(String.join(" — ", values));
            }
        }
        return String.join("\n", lines);
    }

    private static void fillBody(
        IBody body,
        Map<String, String> fields) {
        for (var element : body.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph) {
                fillParagraph(paragraph, fields);
            } else if (element instanceof XWPFTable table) {
                table.getRows().forEach(row -> row.getTableCells().forEach(cell -> fillBody(cell, fields)));
            }
        }
    }

    private static void fillParagraph(
        XWPFParagraph paragraph,
        Map<String, String> fields) {
        List<CTText> nodes = paragraph.getRuns().stream().flatMap(run -> run.getCTR().getTList().stream()).toList();
        var original = new StringBuilder();
        int[] offsets = new int[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            offsets[i] = original.length();
            original.append(nodes.get(i).getStringValue());
        }
        var matches = FIELD.matcher(original).results().filter(match -> fields.containsKey(match.group(1))).toList();
        for (var match : matches.reversed()) {
            int first = nodeAt(offsets, match.start());
            int last = nodeAt(offsets, match.end() - 1);
            CTText start = nodes.get(first);
            CTText end = nodes.get(last);
            String prefix = start.getStringValue().substring(0, match.start() - offsets[first]);
            String suffix = end.getStringValue().substring(match.end() - offsets[last]);
            String value = fields.get(match.group(1));
            String replacement = prefix + value + (start == end ? suffix : "");
            writeLines(start, replacement);
            if (start != end) {
                for (int i = first + 1; i < last; i++) {
                    nodes.get(i).setStringValue("");
                }
                end.setStringValue(suffix);
            }
        }
    }

    private static int nodeAt(
        int[] offsets,
        int index) {
        for (int i = offsets.length - 1; i >= 0; i--) {
            if (offsets[i] <= index && (i == offsets.length - 1 || offsets[i + 1] > index)) {
                return i;
            }
        }
        throw new IllegalStateException("Missing DOCX text position for " + index);
    }

    private static void writeLines(
        CTText node,
        String value) {
        String[] lines = value.split("\\R", -1);
        node.setStringValue(lines[0]);
        node.setSpace(org.apache.xmlbeans.impl.xb.xmlschema.SpaceAttribute.Space.PRESERVE);
        if (lines.length == 1) {
            return;
        }
        try (var cursor = node.newCursor()) {
            cursor.toEndToken();
            cursor.toNextToken();
            for (int i = 1; i < lines.length; i++) {
                cursor.insertElement(new QName(WORD_NS, "br"));
                cursor.beginElement(new QName(WORD_NS, "t"));
                cursor.insertAttributeWithValue(new QName("http://www.w3.org/XML/1998/namespace", "space"), "preserve");
                cursor.insertChars(lines[i]);
                cursor.toNextToken();
            }
        }
    }
}
