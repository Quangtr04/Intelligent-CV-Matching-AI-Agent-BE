package com.example.intelligent_cv_matching_ai_agent.util.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumeTemplateHtml;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumePlaceholders;
import com.example.intelligent_cv_matching_ai_agent.dto.response.shared.resume.ResumeTemplatePreviewResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.example.intelligent_cv_matching_ai_agent.util.shared.FlowSupport;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeSocialIcons;
import tools.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.object;

/** Binds reviewed facts as escaped text into the same template slots used by the editor. */
public final class ResumePdfHtml {

    private ResumePdfHtml() {
    }

    public static ResumeTemplatePreviewResponse preview(
        Map<String, Object> resume,
        String html,
        String css) {
        if (html.isBlank())
            return new ResumeTemplatePreviewResponse(render(resume, ""), List.of());
        var template = ResumePlaceholders.compile(html);
        String combined = ResumeTemplateHtml.withCss(template.html(), css);
        String rendered = ResumePlaceholders.dynamic(combined)
            ? ResumePlaceholders
                .render(new ResumePlaceholders.Template(combined, template.placeholders()), displayData(resume))
            : combined;
        return new ResumeTemplatePreviewResponse(renderDocument(resume, rendered), template.placeholders());
    }

    public static ResumeTemplatePreviewResponse samplePreview(
        String html,
        String css,
        String language) {
        return preview(
            Map.of(
                "title",
                "CV preview",
                "language",
                language == null ? "vi" : language,
                "structured_data",
                sampleData()
            ),
            html,
            css
        );
    }

    private static Map<String, Object> sampleData() {
        return Map.ofEntries(
            Map.entry("full_name", "Nguyễn Minh Anh"),
            Map.entry("email", "minh.anh@example.com"),
            Map.entry("phone", "090 000 0000"),
            Map.entry("location", "Hà Nội"),
            Map.entry("position", "Software Engineer"),
            Map.entry("summary", "Software engineer building reliable web applications."),
            Map.entry("skills", List.of(Map.of("name", "Java"), Map.of("name", "PostgreSQL"))),
            Map.entry(
                "experience",
                List.of(
                    Map.of(
                        "job_title",
                        "Software Engineer",
                        "company_name",
                        "Example Studio",
                        "description",
                        "Developed and maintained internal APIs.",
                        "start_date",
                        "2023-01-01"
                    )
                )
            ),
            Map.entry("education", List.of(Map.of("school_name", "Example University", "degree", "BSc"))),
            Map.entry(
                "projects",
                List.of(Map.of("project_name", "Job Board", "description", "Built a job search page."))
            ),
            Map.entry("certifications", List.of(Map.of("name", "Cloud Fundamentals", "issuer", "Example Academy"))),
            Map.entry(
                "frontend_fields",
                Map.of(
                    "dob",
                    "2000-01-01",
                    "languages",
                    List.of(Map.of("name", "English", "level", "B2")),
                    "github",
                    "https://github.com/example",
                    "linkedin",
                    "https://www.linkedin.com/in/example"
                )
            )
        );
    }

    /** Hash only rendered inputs; row IDs, primary flags and unused editor metadata do not change the PDF. */
    public static String inputHash(
        ObjectMapper mapper,
        Map<String, Object> resume,
        String template) {
        return FlowSupport.hash("cv-pdf-v2\n" + render(resume, template));
    }

    public static String render(
        Map<String, Object> resume,
        String template) {
        String html;
        if (template == null || template.isBlank()) {
            html = defaultTemplate("en".equals(resume.get("language")));
        } else if (ResumePlaceholders.dynamic(template)) {
            html = ResumePlaceholders.render(ResumePlaceholders.compile(template), displayData(resume));
        } else {
            html = ResumeTemplateHtml.normalize(template);
        }
        return renderDocument(resume, html);
    }

    private static String renderDocument(
        Map<String, Object> resume,
        String html) {
        Document document = Jsoup.parse(html);
        if (document.selectFirst(".pdf-document .pdf-page") != null) {
            // PDF text has absolute coordinates and the artwork can contain source CV content.
            // Use the normal flowing CV layout for candidate data instead of drawing over that source.
            document = Jsoup.parse(defaultTemplate("en".equals(resume.get("language"))));
        }
        document.outputSettings().charset(java.nio.charset.StandardCharsets.UTF_8);
        document.select("meta[http-equiv]").remove();
        document.head().prependElement("meta").attr("charset", "utf-8");
        document.head().prependElement("meta").attr("http-equiv", "Content-Security-Policy")
            .attr("content", "default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src 'none'");
        document.title(text(resume, "title"));
        if (document.selectFirst("[data-cv-field], [data-cv-section]") != null)
            bindLegacySlots(document, resume);
        Map<String, Object> presentation = object(object(resume.get("structured_data")).get("frontend_fields"));
        for (String provider : List.of("linkedin", "github")) {
            var slots = document.select("[data-cv-field=" + provider + "], .cv-social-slot-" + provider);
            var link = ResumeSocialIcons.link(provider, text(presentation, provider));
            if (link == null) {
                slots.remove();
            } else {
                slots.forEach(slot -> slot.empty().appendChild(link.clone()));
            }
        }
        document.head().appendElement("style").text("""
            @page { size: A4; margin: 12mm; }
            @media print { html, body { width: auto !important; min-height: 0 !important; }
              * { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
              [data-cv-section] { height: auto !important; overflow: visible !important; }
              h1, h2, h3, h4 { break-after: avoid; } }
            .cv-entry-text { white-space: pre-wrap; overflow-wrap: anywhere; }
            .cv-entry { margin: 0 0 12px; break-inside: avoid; }
            .cv-entry-title { font-weight: 700; }
            .cv-entry-period { font-size: .9em; color: #475569; }
            .cv-entry-items { padding-left: 18px; }
            """);
        return "<!DOCTYPE html>\n" + document.outerHtml();
    }

    private static Map<String, Object> displayData(
        Map<String, Object> resume) {
        return ResumeData
            .withSkillGroupLabels(object(resume.get("structured_data")), "en".equals(resume.get("language")));
    }

    private static void bindLegacySlots(
        Document document,
        Map<String, Object> resume) {
        Map<String, Object> data = displayData(resume);
        boolean english = "en".equals(resume.get("language"));
        setField(document, "fullName", text(data, "full_name"));
        setField(document, "headline", text(data, "position"));
        Map<String, Object> presentation = object(data.get("frontend_fields"));
        String dob = text(presentation, "dob");
        var dobSlots = document.select(".cv-dob");
        if (dob.isBlank()) {
            document.select(".cv-dob-row").remove();
            dobSlots.remove();
        } else {
            String formattedDob = dob.replaceFirst("^(\\d{4})-(\\d{2})-(\\d{2})$", "$3/$2/$1");
            dobSlots.forEach(slot -> slot.text(formattedDob));
        }
        String contact = java.util.stream.Stream.of(
            text(data, "email"),
            text(data, "phone"),
            dobSlots.isEmpty() ? dob : "",
            text(data, "location"),
            text(presentation, "website")
        ).filter(value -> !value.isBlank()).collect(java.util.stream.Collectors.joining(" | "));
        document.select("[data-cv-field=contact]").forEach(slot -> {
            slot.text(contact);
            for (String provider : List.of("linkedin", "github")) {
                if (document.selectFirst("[data-cv-field=" + provider + "], .cv-social-slot-" + provider) != null) {
                    continue;
                }
                var link = ResumeSocialIcons.link(provider, text(presentation, provider));
                if (link != null) {
                    if (!slot.text().isBlank()) {
                        slot.appendText(" | ");
                    }
                    slot.appendChild(link);
                }
            }
            if (slot.text().isBlank()) {
                slot.remove();
            }
        });
        setPhoto(document, text(presentation, "avatarUrl"), text(data, "full_name"));
        for (String section : List.of("summary", "experience", "education", "skills", "projects", "certifications")) {
            Element content = new Element("div");
            if (section.equals("summary")) {
                String summary = text(data, "summary");
                boolean structured =
                    !summary.isBlank() || List.of("experience", "education", "projects", "skills", "certifications")
                        .stream().anyMatch(key -> data.get(key) instanceof List<?> rows && !rows.isEmpty());
                if (!structured) {
                    summary = text(resume, "raw_content");
                }
                if (!summary.isBlank()) {
                    content.appendElement("p").addClass("cv-entry-text").text(summary);
                }
            } else if (data.get(section) instanceof List<?> entries) {
                for (Object value : entries) {
                    appendEntry(content, section, object(value), english);
                }
            }
            if (section.equals("skills")) {
                if (presentation.get("softSkills") instanceof List<?> skills) {
                    for (Object skill : skills) {
                        if (skill instanceof String name && !name.isBlank()) {
                            appendEntry(content, section, Map.of("name", name), english);
                        }
                    }
                }
                if (presentation.get("languages") instanceof List<?> languages) {
                    for (Object value : languages) {
                        Map<String, Object> language = object(value);
                        String name = text(language, "name");
                        String level = text(language, "level");
                        if (!name.isBlank()) {
                            content.appendElement("p").addClass("cv-entry-text").text(
                                (english ? "Languages: " : "Ngoại ngữ: ") + name
                                    + (level.isBlank() ? "" : " (" + level + ")")
                            );
                        }
                    }
                }
            } else if (section.equals("certifications") && presentation.get("awards") instanceof List<?> awards) {
                for (Object value : awards) {
                    Map<String, Object> award = object(value);
                    if (!text(award, "title").isBlank()) {
                        appendEntry(
                            content,
                            section,
                            Map.of(
                                "name",
                                text(award, "title"),
                                "issuer",
                                text(award, "issuer"),
                                "display_date",
                                text(award, "year"),
                                "description",
                                text(award, "description")
                            ),
                            english
                        );
                    }
                }
            }
            for (Element slot : document.select("[data-cv-section=" + section + "]")) {
                if (content.children().isEmpty()) {
                    removeEmptySection(slot);
                    continue;
                }
                Element heading = slot.children().stream().filter(child -> child.tagName().matches("h[1-4]"))
                    .findFirst().orElse(null);
                Element savedHeading = heading == null ? null : heading.clone();
                slot.empty();
                if (savedHeading != null) {
                    slot.appendChild(savedHeading);
                }
                for (Element child : content.children()) {
                    slot.appendChild(child.clone());
                }
            }
        }
    }

    private static void setPhoto(
        Document document,
        String photo,
        String fullName) {
        var slots = document.select(".cv-avatar, .cv-photo");
        if (!ResumeData.isEmbeddedAvatar(photo)) {
            document.select(".cv-photo").remove();
            document.select(".cv-avatar").forEach(slot -> slot.text(initials(fullName)));
            return;
        }

        Element image = new Element("img").attr("src", photo).attr("alt", fullName);
        if (slots.isEmpty()) {
            Element name = document.selectFirst("[data-cv-field=fullName]");
            if (name != null && !document.body().hasClass("cvb")) {
                name.before(
                    image.attr("style", "width:86px;height:86px;object-fit:cover;border-radius:8px;margin-bottom:8px")
                );
            }
        } else {
            image.attr("style", "display:block;width:100%;height:100%;object-fit:cover;border-radius:inherit");
            slots.forEach(slot -> slot.empty().appendChild(image.clone()));
        }
    }

    private static void appendEntry(
        Element parent,
        String section,
        Map<String, Object> row,
        boolean english) {
        Element entry = parent.appendElement("div").addClass("cv-entry");
        List<String> headings = switch (section) {
            case "experience" -> List.of("job_title", "company_name");
            case "education" -> List.of("degree", "major", "school_name");
            case "projects" -> List.of("project_name", "role");
            default -> List.of("name", "issuer");
        };
        String heading = headings.stream().map(key -> text(row, key)).filter(value -> !value.isBlank())
            .collect(java.util.stream.Collectors.joining(" - "));
        entry.appendElement("div").addClass("cv-entry-title").text(heading);
        if (row.get("group_members") instanceof List<?> members) {
            Element list = entry.appendElement("ul").addClass("cv-entry-items");
            members.forEach(member -> list.appendElement("li").text(member.toString()));
        }
        String from = text(row, section.equals("certifications") ? "display_date" : "display_start_date");
        if (from.isBlank()) {
            from = text(row, section.equals("certifications") ? "issue_date" : "start_date");
        }
        String to = Boolean.TRUE.equals(row.get("is_current"))
            ? (english ? "Present" : "Hiện tại")
            : text(row, "display_end_date");
        if (to.isBlank()) {
            to = text(row, section.equals("certifications") ? "expiry_date" : "end_date");
        }
        if (!from.isBlank() || !to.isBlank()) {
            entry.appendElement("div").addClass("cv-entry-period").text(from + (to.isBlank() ? "" : " - " + to));
        }
        for (String key : List.of("location", "description", "gpa", "project_url", "credential_url")) {
            String value = text(row, key);
            if (!value.isBlank()) {
                entry.appendElement("p").addClass("cv-entry-text").text(value);
            }
        }
        if (row.get("technologies") instanceof List<?> technologies && !technologies.isEmpty()) {
            entry.appendElement("p").text(String.join(", ", technologies.stream().map(Object::toString).toList()));
        }
        if (row.get("highlights") instanceof List<?> highlights && !highlights.isEmpty()) {
            Element list = entry.appendElement("ul").addClass("cv-entry-items");
            highlights.forEach(value -> list.appendElement("li").text(value.toString()));
        }
    }

    private static void setField(
        Document document,
        String field,
        String value) {
        document.select("[data-cv-field=" + field + "]").forEach(element -> {
            if (value.isBlank()) {
                element.remove();
            } else {
                element.text(value);
            }
        });
    }

    private static void removeEmptySection(
        Element slot) {
        if (slot.is("section, .cv-section")) {
            slot.remove();
            return;
        }
        Element section = slot.parent() == null ? null : slot.parent().closest("section, .cv-section");
        if (section != null && section.select("[data-cv-section]").size() == 1) {
            section.remove();
            return;
        }
        Element previous = slot.previousElementSibling();
        if (previous != null && previous.tagName().matches("h[1-4]")) {
            previous.remove();
        }
        slot.remove();
    }

    private static String text(
        Map<String, Object> data,
        String key) {
        return Objects.toString(data.get(key), "").strip();
    }

    private static String initials(
        String name) {
        String[] words = name.split("\\s+");
        StringBuilder result = new StringBuilder();
        for (int index = Math.max(0, words.length - 2); index < words.length; index++) {
            if (!words[index].isEmpty()) {
                result.appendCodePoint(words[index].codePointAt(0));
            }
        }
        return result.isEmpty() ? "CV" : result.toString().toUpperCase(java.util.Locale.ROOT);
    }

    private static String defaultTemplate(
        boolean english) {
        String[] headings = english
            ? new String[]{"Profile", "Experience", "Education", "Skills", "Projects", "Certifications"}
            : new String[]{"Giới thiệu", "Kinh nghiệm", "Học vấn", "Kỹ năng", "Dự án", "Chứng chỉ"};
        StringBuilder html = new StringBuilder("""
            <html><head><meta charset="utf-8"><style>
            body { font: 11pt/1.5 Arial, sans-serif; color: #172b40; margin: 0; }
            header { padding-bottom: 16px; border-bottom: 3px solid #197585; margin-bottom: 20px; }
            h1 { font-size: 27pt; line-height: 1.2; margin: 0 0 7px; }
            [data-cv-field=headline] { font-size: 14pt; color: #197585; margin: 0 0 8px; }
            [data-cv-field=contact] { font-size: 9pt; color: #475569; margin: 0; overflow-wrap: anywhere; }
            h2 { font-size: 12pt; color: #197585; border-bottom: 1px solid #dce7eb; padding-bottom: 4px; }
            p { margin: 4px 0; } section { margin-bottom: 16px; }
            </style></head><body><header><h1 data-cv-field="fullName"></h1>
            <p data-cv-field="headline"></p><p data-cv-field="contact"></p></header>
            """);
        List<String> sections = List.of("summary", "experience", "education", "skills", "projects", "certifications");
        for (int index = 0; index < sections.size(); index++) {
            html.append("<section class=\"cv-section\"><h2>").append(headings[index])
                .append("</h2><div data-cv-section=\"").append(sections.get(index)).append("\"></div></section>");
        }
        return html.append("</body></html>").toString();
    }
}
