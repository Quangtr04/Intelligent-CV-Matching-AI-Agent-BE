package com.example.intelligent_cv_matching_ai_agent.admin;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.admin.resume.ResumePlaceholders;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumePdfHtml;
import java.util.List;
import java.util.Map;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResumePlaceholdersTests {

    @Test
    void socialIconsFollowEachValidLinkWithoutDuplicatingExplicitSlots() {
        String template = """
            <h1>{{fullName}}</h1><p data-cv-field="contact"></p><p>{{github}}</p>
            """;
        for (var links : List.of(
            Map.of("github", "github.com/minh"),
            Map.of("linkedin", "https://www.linkedin.com/in/minh"),
            Map.of("github", "github.com/minh", "linkedin", "https://www.linkedin.com/in/minh"),
            Map.<String, String>of()
        )) {
            var data = Map.of("full_name", "Minh", "frontend_fields", links);
            var result = Jsoup.parse(ResumePdfHtml.preview(Map.of("structured_data", data), template, "").html());
            var icons = result.select("a[data-cv-social]");
            assertEquals(links.keySet(), new java.util.HashSet<>(icons.eachAttr("data-cv-social")));
            assertEquals(links.size(), icons.size());
            assertEquals(links.size(), icons.select("svg path").size());
        }
        var invalid =
            Map.of("full_name", "Minh", "frontend_fields", Map.of("github", "https://github.com.evil.test/me"));
        var rendered = Jsoup.parse(ResumePdfHtml.preview(Map.of("structured_data", invalid), template, "").html());
        assertTrue(rendered.select("a[data-cv-social]").isEmpty());
    }

    @Test
    void extractsUniqueMetadataInSourceOrderAndRendersMultipleRecords() {
        String html = """
            <main>
              <h1>{{fullName}}</h1><footer>{{fullName}} {{email}}</footer>
              <ul>{{#each skills}}<li>{{this}}</li>{{/each}}</ul>
              <section>{{#each experiences}}
                <h2>{{position}}</h2><p>{{this.company}} · {{description}}</p>
              {{/each}}</section>
              <p>{{dateOfBirth}} {{address}}</p>
              <div>{{#each languages}}<p>{{name}} {{level}}</p>{{/each}}</div>
            </main>
            """;
        var template = ResumePlaceholders.compile(html);
        assertEquals(
            List.of("fullName", "email", "skills", "experiences", "dateOfBirth", "address", "languages"),
            template.placeholders().stream().map(ResumePlaceholders.Metadata::id).toList()
        );
        assertTrue(template.placeholders().getFirst().required());
        assertEquals("DATE", template.placeholders().get(4).type());
        String name = "<img src=x onerror=alert(1)> & {{email}}";
        var data = Map.<String, Object>of(
            "full_name",
            name,
            "email",
            "candidate@example.com",
            "skills",
            List.of(Map.of("name", "Java"), Map.of("name", "GitLab")),
            "experience",
            List.of(
                Map.of("job_title", "Engineer", "company_name", "A"),
                Map.of("job_title", "Developer", "company_name", "B", "description", "<script>unsafe</script>")
            ),
            "frontend_fields",
            Map.of("dob", "2000-01-01", "languages", List.of(Map.of("name", "English", "level", "B2")))
        );
        var preview = ResumePdfHtml.preview(Map.of("structured_data", data), html, "h1 { color: navy; }");
        var rendered = Jsoup.parse(preview.html());
        assertEquals(name, rendered.selectFirst("h1").text());
        assertEquals(List.of("Java", "GitLab"), rendered.select("li").eachText());
        assertEquals(List.of("Engineer", "Developer"), rendered.select("h2").eachText());
        assertTrue(rendered.body().text().contains("English B2"));
        assertTrue(rendered.body().text().contains("2000-01-01"));
        assertTrue(rendered.select("img,script,[onerror]").isEmpty());
        assertTrue(rendered.select("style").stream().anyMatch(style -> style.data().contains("color: navy")));
        assertNotNull(rendered.selectFirst("meta[http-equiv=Content-Security-Policy]"));
    }

    @Test
    void rejectsMalformedExpressionsUnknownPropertiesAndUnsafeLocations() {
        for (String source : List.of(
            "<p>{{email}}</p>",
            "<p>{{fullName}} {{passwordHash}}</p>",
            "<p>{{fullName}} {{skills}}</p>",
            "<p>{{fullName}} {{{email}}}</p>",
            "<p>{{fullName}} {{email</p>",
            "<p>{{fullName}} {{/each}}</p>",
            "<p>{{fullName}} {{#each skills}}{{this}}</p>",
            "<p>{{fullName}} {{#each skills}}{{#each projects}}{{name}}{{/each}}{{/each}}</p>",
            "<p>{{fullName}} {{#each experiences}}{{userId}}{{/each}}</p>",
            "<p>{{fullName}} {{#each experiences}}{{../email}}{{/each}}</p>",
            "<p>{{fullName}}{{#each skills}}</p><p>{{this}}{{/each}}</p>",
            "<p title='{{email}}'>{{fullName}}</p>",
            "<p onclick='alert(1)'>{{fullName}}</p>",
            "<p>{{fullName}}</p><script>alert(1)</script>",
            "<p>{{fullName}}</p><a href='javascript:alert(1)'>Click</a>"
        )) {
            assertThrows(ApiException.class, () -> ResumePlaceholders.compile(source), source);
        }
        assertThrows(
            ApiException.class,
            () -> ResumePdfHtml
                .preview(Map.of(), "<p>{{fullName}}</p>", "body { background: url(https://example.com/a.png); }")
        );
        assertThrows(
            ApiException.class,
            () -> ResumePdfHtml.preview(Map.of(), "<p>{{fullName}}</p>", "@import 'remote.css';")
        );
    }

    @Test
    void rendersMissingOptionalValuesAndEmptyCollections() {
        var template = ResumePlaceholders
            .compile("<p>{{fullName}} {{phone}}</p><ul>{{#each skills}}<li>{{this}}</li>{{/each}}</ul>");
        var rendered = Jsoup.parse(ResumePlaceholders.render(template, Map.of("full_name", "Minh")));
        assertEquals("Minh", rendered.selectFirst("p").text());
        assertTrue(rendered.select("li").isEmpty());
    }
}
