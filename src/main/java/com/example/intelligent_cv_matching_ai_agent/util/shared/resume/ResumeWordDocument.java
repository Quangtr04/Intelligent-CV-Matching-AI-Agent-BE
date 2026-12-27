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
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.*;

public final class ResumeWordDocument {

    public static final String MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final Pattern FIELD =
        Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9]*|custom:[\\p{L}\\p{M}\\p{N} _-]{1,60}?)\\s*}}");

    private static final Pattern CUSTOM_FIELD = Pattern.compile("custom:[\\p{L}\\p{M}\\p{N} _-]{1,60}");

    private static final Pattern SKILL_SLOT = Pattern.compile("k([1-9]|1\\d|20)");

    private static final Pattern HIGHLIGHT_SLOT = Pattern.compile("x(10|[1-9])H(10|[1-9])");

    private static final Pattern CONTENT_FIELD =
        Pattern.compile("skill([1-9]|1\\d|20)|experience(10|[1-9])Highlight(10|[1-9])");

    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static final Map<String, String> SHORT_FIELDS = Map.ofEntries(
        Map.entry("N", "fullName"),
        Map.entry("R", "position"),
        Map.entry("E", "email"),
        Map.entry("P", "phone"),
        Map.entry("A", "address"),
        Map.entry("G", "github"),
        Map.entry("I", "linkedin"),
        Map.entry("W", "website"),
        Map.entry("B", "dateOfBirth"),
        Map.entry("S", "professionalSummary"),
        Map.entry("K", "skills"),
        Map.entry("X", "experiences"),
        Map.entry("U", "education"),
        Map.entry("J", "projects"),
        Map.entry("C", "certifications"),
        Map.entry("L", "languages"),
        Map.entry("Na", "nameLine1"),
        Map.entry("Nb", "nameLine2"),
        Map.entry("Nf", "familyName"),
        Map.entry("Ng", "givenName")
    );

    private static final Map<String, String> SHORT_EXPERIENCE = Map.of(
        "C",
        "Company",
        "R",
        "Role",
        "L",
        "Location",
        "S",
        "StartDate",
        "E",
        "EndDate",
        "D",
        "Description",
        "H",
        "Highlights"
    );

    private static final Map<String, String> SHORT_EDUCATION = Map.of(
        "S",
        "School",
        "B",
        "Degree",
        "M",
        "Major",
        "T",
        "StartDate",
        "E",
        "EndDate",
        "G",
        "Gpa",
        "D",
        "Description",
        "H",
        "Highlights"
    );

    /**
     * A short label such as "Địa chỉ: " right before a field, with the separator before it if any. When the field is
     * empty the label is dropped too, so the CV does not show "Địa chỉ:" with nothing after it.
     */
    private static final Pattern EMPTY_LABEL =
        Pattern.compile("(^\\s*|\\s*[|•·–-]\\s*)[\\p{L}\\p{M}][\\p{L}\\p{M} .]{0,30}:\\s*$");

    private static final Pattern SHORT_INDEXED = Pattern.compile("([xu])(10|[1-9])([A-Z][a-zA-Z]*)");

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
        var present = FIELD.matcher(documentText(bytes)).results().map(match -> canonicalField(match.group(1)))
            .collect(java.util.stream.Collectors.toSet());
        if (java.util.Collections.disjoint(present, List.of("fullName", "familyName", "givenName"))
            && !(present.contains("nameLine1") && present.contains("nameLine2"))) {
            throw ApiException.badRequest("Add a name field to the Word template before saving");
        }
    }

    private static String canonicalField(
        String field) {
        var skill = SKILL_SLOT.matcher(field);
        if (skill.matches()) {
            return "skill" + skill.group(1);
        }
        var highlight = HIGHLIGHT_SLOT.matcher(field);
        if (highlight.matches()) {
            return "experience" + highlight.group(1) + "Highlight" + highlight.group(2);
        }
        var indexed = SHORT_INDEXED.matcher(field);
        if (indexed.matches()) {
            boolean work = "x".equals(indexed.group(1));
            var suffix = (work ? SHORT_EXPERIENCE : SHORT_EDUCATION).get(indexed.group(3));
            if (suffix != null) {
                return (work ? "experience" : "education") + indexed.group(2) + suffix;
            }
        }
        return SHORT_FIELDS.getOrDefault(field, field);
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
        return fill(source, data, Map.of());
    }

    public static byte[] fill(
        byte[] source,
        Map<String, Object> data,
        Map<String, Object> supplied) {
        try (var doc = open(source)) {
            var fields = wordFields(data);
            supplied.forEach(
                (
                    key,
                    value) -> {
                    if (value instanceof String input && allowsTemplateValue(key)) {
                        fields.put(key, input);
                    }
                }
            );
            fillBody(doc, fields);
            doc.getHeaderList().forEach(header -> fillBody(header, fields));
            doc.getFooterList().forEach(footer -> fillBody(footer, fields));
            return write(doc);
        } catch (IOException error) {
            throw ApiException.badRequest("Could not fill the DOCX template");
        }
    }

    static boolean allowsTemplateValue(
        String key) {
        return CUSTOM_FIELD.matcher(key).matches() || CONTENT_FIELD.matcher(key).matches();
    }

    public static List<String> templateFields(
        byte[] source) {
        var known = wordFields(Map.of());
        return FIELD.matcher(documentText(source)).results().map(match -> canonicalField(match.group(1))).map(
            field -> List.of("nameLine1", "nameLine2", "familyName", "givenName").contains(field) ? "fullName" : field
        ).flatMap(
            field -> "socialLinks".equals(field)
                ? java.util.stream.Stream.of("github", "linkedin")
                : java.util.stream.Stream.of(field)
        ).filter(field -> known.containsKey(field) || CUSTOM_FIELD.matcher(field).matches()).distinct().toList();
    }

    private static Map<String, String> wordFields(
        Map<String, Object> data) {
        var fields = fieldsFor(data);
        fields.put(
            "socialLinks",
            socialLinks(fields).stream().map(link -> link.attr("href"))
                .collect(java.util.stream.Collectors.joining("  "))
        );
        String name = fields.get("fullName").strip();
        int split = name.lastIndexOf(' ');
        fields.put("nameLine1", split < 0 ? name : name.substring(0, split).stripTrailing());
        fields.put("nameLine2", split < 0 ? "" : name.substring(split + 1));
        String orderedName = name.replaceAll("(?U)\\s+", " ").strip();
        boolean familyFirst = !"en".equalsIgnoreCase(text(data.get("language")));
        int nameSeparator = familyFirst ? orderedName.indexOf(' ') : orderedName.lastIndexOf(' ');
        String leading = nameSeparator < 0 ? "" : orderedName.substring(0, nameSeparator);
        String trailing = nameSeparator < 0 ? "" : orderedName.substring(nameSeparator + 1);
        fields.put("familyName", familyFirst ? leading : trailing);
        fields.put("givenName", nameSeparator < 0 ? orderedName : familyFirst ? trailing : leading);
        var skills = array(data.get("skills"));
        for (int index = 0; index < 20; index++) {
            Object skill = index < skills.size() ? skills.get(index) : "";
            fields.put("skill" + (index + 1), skill instanceof String value ? value : text(object(skill).get("name")));
        }
        var experiences = array(data.get("experience"));
        for (int index = 0; index < 10; index++) {
            var row = index < experiences.size() ? object(experiences.get(index)) : Map.<String, Object>of();
            var highlights = array(row.get("highlights"));
            var lines = text(row.get("description")).lines().toList();
            for (int line = 0; line < 10; line++) {
                String value = line < highlights.size()
                    ? text(highlights.get(line))
                    : highlights.isEmpty() && line < lines.size() ? lines.get(line) : "";
                fields.put("experience" + (index + 1) + "Highlight" + (line + 1), value);
            }
        }
        return fields;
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
        fields.put(
            "dateOfBirth",
            dayMonthYear(birthDate.isBlank() ? text(object(data.get("frontend_fields")).get("dob")) : birthDate)
        );
        fields.put("professionalSummary", text(data.get("summary")));
        fields.put("skills", array(data.get("skills")).stream().map(item -> {
            var row = object(item);
            String name = item instanceof String value ? value.strip() : text(row.get("name")).strip();
            if (row.get("group_members") instanceof List<?> members) {
                return name + members.stream().map(member -> "\n    • " + member)
                    .collect(java.util.stream.Collectors.joining());
            }
            return name.isEmpty() ? "" : "• " + name;
        }).filter(name -> !name.isEmpty()).collect(java.util.stream.Collectors.joining("\n")));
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

    /** Shows an ISO birth date (yyyy-MM-dd) the way Vietnamese and English CVs write it: dd/MM/yyyy. */
    static String dayMonthYear(
        String date) {
        return date.matches("\\d{4}-\\d{2}-\\d{2}")
            ? date.substring(8, 10) + "/" + date.substring(5, 7) + "/" + date.substring(0, 4)
            : date;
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
                String value = key.endsWith("_date") ? displayDate(row, key) : text(row.get(key));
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
        if (paragraph.getText().strip().matches("\\{\\{\\s*socialLinks\\s*}}")) {
            fillSocialLinks(paragraph, fields);
            return;
        }
        List<CTText> nodes = paragraph.getRuns().stream().flatMap(run -> run.getCTR().getTList().stream()).toList();
        var original = new StringBuilder();
        int[] offsets = new int[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            offsets[i] = original.length();
            original.append(nodes.get(i).getStringValue());
        }
        var matches = FIELD.matcher(original).results()
            .filter(
                match -> fields.containsKey(canonicalField(match.group(1)))
                    || CUSTOM_FIELD.matcher(match.group(1)).matches()
            ).toList();
        for (var match : matches.reversed()) {
            int first = nodeAt(offsets, match.start());
            int last = nodeAt(offsets, match.end() - 1);
            CTText start = nodes.get(first);
            CTText end = nodes.get(last);
            String prefix = start.getStringValue().substring(0, match.start() - offsets[first]);
            String suffix = end.getStringValue().substring(match.end() - offsets[last]);
            String field = canonicalField(match.group(1));
            String value = fields.getOrDefault(field, "");
            value =
                reuseFirstSkillBullet(field, value, original.substring(0, match.start()), paragraph.getNumID() != null);
            if (value.isBlank() && start == end) {
                var label = EMPTY_LABEL.matcher(prefix);
                if (label.find()) {
                    prefix = prefix.substring(0, label.start());
                    if (label.group(1).isBlank()) {
                        suffix = suffix.replaceFirst("^\\s*[|•·–-]\\s*", "");
                    }
                }
            }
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

    private static List<org.jsoup.nodes.Element> socialLinks(
        Map<String, String> fields) {
        return List.of("github", "linkedin").stream()
            .map(provider -> ResumeSocialIcons.link(provider, fields.getOrDefault(provider, "")))
            .filter(java.util.Objects::nonNull).toList();
    }

    private static void fillSocialLinks(
        XWPFParagraph paragraph,
        Map<String, String> fields) {
        var runs = paragraph.getRuns();
        var style = runs.isEmpty() ? null : runs.getFirst().getCTR().getRPr();
        if (style != null) {
            style = (org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr) style.copy();
        }
        for (int index = runs.size() - 1; index >= 0; index--) {
            paragraph.removeRun(index);
        }
        boolean first = true;
        for (var link : socialLinks(fields)) {
            if (!first) {
                paragraph.createRun().setText("  ");
            }
            first = false;
            var run = paragraph.createHyperlinkRun(link.attr("href"));
            if (style != null) {
                run.getCTR().setRPr(style);
            }
            String provider = link.attr("data-cv-social");
            try (var image = ResumeWordDocument.class.getResourceAsStream("/resume-icons/" + provider + ".png")) {
                if (image != null) {
                    run.addPicture(image, PictureType.PNG, provider + ".png", Units.toEMU(10), Units.toEMU(10));
                }
            } catch (IOException | InvalidFormatException error) {
                throw ApiException.badRequest("Could not insert the social link icon");
            }
            run.setText(" " + link.text());
        }
    }

    static String reuseFirstSkillBullet(
        String field,
        String value,
        String prefix,
        boolean nativeBullet) {
        if ("skills".equals(field) && value.startsWith("• ")
            && (prefix.matches("\\s*[•·▪◦●‣-]\\s*") || nativeBullet && prefix.isBlank())) {
            return value.substring(2);
        }
        return value;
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
