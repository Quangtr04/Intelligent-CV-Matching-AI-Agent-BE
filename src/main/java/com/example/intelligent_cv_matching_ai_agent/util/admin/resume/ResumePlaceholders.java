package com.example.intelligent_cv_matching_ai_agent.util.admin.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.array;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.object;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.text;

/** A restricted Handlebars-compatible grammar with an explicit CV data model. */
public final class ResumePlaceholders {

    private static final Pattern TOKEN = Pattern.compile("\\{\\{([^{}]*)}}(?!})|\\{\\{");

    private static final Pattern TEXT_TOKEN = Pattern.compile(TOKEN.pattern() + "|}}");

    private static final Pattern DOCUMENT =
        Pattern.compile("(?is)^\\s*<(?:!doctype\\s|html[\\s>]|head[\\s>]|body[\\s>])");

    private static final int MAX_RENDERED_LENGTH = 2_000_000;

    private static final List<Field> LIBRARY = List.of(
        new Field("fullName", "Full name", "TEXT", true, "full_name", Map.of()),
        new Field("email", "Email", "TEXT", false, "email", Map.of()),
        new Field("phone", "Phone", "TEXT", false, "phone", Map.of()),
        new Field("address", "Address", "TEXT", false, "location", Map.of()),
        new Field("dateOfBirth", "Date of birth", "DATE", false, "dob", Map.of()),
        new Field("github", "GitHub", "TEXT", false, "github", Map.of()),
        new Field("linkedin", "LinkedIn", "TEXT", false, "linkedin", Map.of()),
        new Field("professionalSummary", "Professional summary", "TEXT", false, "summary", Map.of()),
        new Field("skills", "Skills", "ARRAY", false, "skills", Map.of("this", "name")),
        new Field(
            "experiences",
            "Work experience",
            "ARRAY",
            false,
            "experience",
            Map.of(
                "position",
                "job_title",
                "company",
                "company_name",
                "description",
                "description",
                "startDate",
                "start_date",
                "endDate",
                "end_date"
            )
        ),
        new Field(
            "education",
            "Education",
            "ARRAY",
            false,
            "education",
            Map.of(
                "school",
                "school_name",
                "degree",
                "degree",
                "major",
                "major",
                "gpa",
                "gpa",
                "description",
                "description",
                "startDate",
                "start_date",
                "endDate",
                "end_date"
            )
        ),
        new Field(
            "projects",
            "Projects",
            "ARRAY",
            false,
            "projects",
            Map.of("name", "project_name", "role", "role", "description", "description")
        ),
        new Field(
            "certifications",
            "Certifications",
            "ARRAY",
            false,
            "certifications",
            Map.of("name", "name", "issuer", "issuer", "issueDate", "issue_date", "expiryDate", "expiry_date")
        ),
        new Field("languages", "Languages", "ARRAY", false, "languages", Map.of("name", "name", "level", "level"))
    );

    private ResumePlaceholders() {
    }

    public record Metadata(
        String id,
        String name,
        String type,
        boolean required
    ) {
    }

    public record LibraryEntry(
        String id,
        String name,
        String type,
        boolean required,
        List<String> properties
    ) {
    }

    public record Template(
        String html,
        List<Metadata> placeholders
    ) {
    }

    private record Field(
        String id,
        String name,
        String type,
        boolean required,
        String path,
        Map<String, String> properties
    ) {

        Metadata metadata() {
            return new Metadata(id, name, type, required);
        }
    }

    public static List<LibraryEntry> library() {
        return LIBRARY.stream()
            .map(
                field -> new LibraryEntry(
                    field.id,
                    field.name,
                    field.type,
                    field.required,
                    field.properties.keySet().stream().sorted().toList()
                )
            ).toList();
    }

    public static boolean dynamic(
        String html) {
        return html != null && html.contains("{{");
    }

    public static Template compile(
        String source) {
        if (source == null || source.isBlank() || source.length() > 200000)
            throw invalid("must contain between 1 and 200000 characters");
        String documentSource = DOCUMENT.matcher(source).find()
            ? source
            : "<!doctype html><html><head><meta charset=utf-8></head><body>" + source + "</body></html>";
        String html = ResumeTemplateHtml.normalizeDraft(documentSource);
        if (!dynamic(html))
            return new Template(ResumeTemplateHtml.normalize(html), List.of());
        var document = Jsoup.parse(html);
        Map<String, Metadata> used = new LinkedHashMap<>();
        Field collection = null;
        Node collectionParent = null;
        long tokenCount = 0;

        for (TextNode node : document.body().nodeStream().filter(TextNode.class::isInstance).map(TextNode.class::cast)
            .toList()) {
            var matcher = TEXT_TOKEN.matcher(node.getWholeText());
            while (matcher.find()) {
                tokenCount++;
                String expression = expression(matcher.group(1));
                if (expression.startsWith("#each ")) {
                    if (collection != null)
                        throw invalid("nested each blocks are unsupported");
                    collection = field(expression.substring(6).strip());
                    if (collection.properties.isEmpty())
                        throw invalid("each requires an array");
                    collectionParent = node.parent();
                    used.putIfAbsent(collection.id, collection.metadata());
                } else if (expression.equals("/each")) {
                    if (collection == null || collectionParent != node.parent())
                        throw invalid("each must close in the same HTML element where it starts");
                    collection = null;
                    collectionParent = null;
                } else if (collection != null) {
                    String property = expression.startsWith("this.") ? expression.substring(5) : expression;
                    if (!collection.properties.containsKey(property))
                        throw invalid("unknown property '" + expression + "' in " + collection.id);
                } else {
                    Field field = field(expression);
                    if (!field.properties.isEmpty())
                        throw invalid("array '" + field.id + "' must use each");
                    used.putIfAbsent(field.id, field.metadata());
                }
            }
        }
        if (TOKEN.matcher(html).results().count() != tokenCount)
            throw invalid("placeholders are only supported in body text");
        if (collection != null)
            throw invalid("unclosed each block");
        if (!used.containsKey("fullName") && document.select("[data-cv-field=fullName]").isEmpty())
            throw invalid("a fullName placeholder is required");
        return new Template(html, List.copyOf(used.values()));
    }

    public static String render(
        Template template,
        Map<String, Object> data) {
        String html = template.html();
        Map<String, Object> presentation = object(data.get("frontend_fields"));
        var matcher = TOKEN.matcher(html);
        int cursor = 0;
        StringBuilder result = new StringBuilder(html.length());
        while (matcher.find()) {
            append(result, html.substring(cursor, matcher.start()));
            String expression = expression(matcher.group(1));
            if (expression.startsWith("#each ")) {
                Field field = field(expression.substring(6).strip());
                int bodyStart = matcher.end();
                while (matcher.find() && !expression(matcher.group(1)).equals("/each")) {
                    // The compiler has validated the scope and matching end marker.
                }
                String body = html.substring(bodyStart, matcher.start());
                Map<String, Object> source = field.id.equals("languages") ? presentation : data;
                for (Object raw : array(source.get(field.path))) {
                    appendRow(result, body, field, object(raw));
                }
            } else {
                Field field = field(expression);
                if (field.id.equals("github") || field.id.equals("linkedin")) {
                    append(result, "<span class=\"cv-social-slot-" + field.id + "\"></span>");
                } else {
                    Map<String, Object> source = field.id.equals("dateOfBirth") ? presentation : data;
                    append(result, Entities.escape(scalar(source.get(field.path))));
                }
            }
            cursor = matcher.end();
        }
        append(result, html.substring(cursor));
        return result.toString();
    }

    private static void appendRow(
        StringBuilder result,
        String body,
        Field field,
        Map<String, Object> row) {
        var matcher = TOKEN.matcher(body);
        int cursor = 0;
        while (matcher.find()) {
            append(result, body.substring(cursor, matcher.start()));
            String property = expression(matcher.group(1));
            if (property.startsWith("this."))
                property = property.substring(5);
            String path = field.properties.get(property);
            append(result, Entities.escape(scalar(row.get(path))));
            if ("skills".equals(field.id) && "name".equals(path)
                && row.get("group_members") instanceof List<?> members) {
                for (Object member : members) {
                    append(
                        result,
                        "<br><span style=\"padding-inline-start: 1em\">• " + Entities.escape(scalar(member)) + "</span>"
                    );
                }
            }
            cursor = matcher.end();
        }
        append(result, body.substring(cursor));
    }

    private static void append(
        StringBuilder result,
        String value) {
        if (value.length() > MAX_RENDERED_LENGTH - result.length())
            throw invalid("rendered CV exceeds the size limit");
        result.append(value);
    }

    private static String scalar(
        Object value) {
        return value instanceof String || value instanceof Number ? text(value) : "";
    }

    private static String expression(
        String value) {
        if (value == null || value.isBlank())
            throw invalid("incomplete placeholder expression");
        return value.strip();
    }

    private static Field field(
        String key) {
        return LIBRARY.stream().filter(field -> field.id.equals(key)).findFirst()
            .orElseThrow(() -> invalid("unknown placeholder '" + key + "'"));
    }

    private static ApiException invalid(
        String reason) {
        return ApiException.badRequest("htmlContent " + reason);
    }
}
