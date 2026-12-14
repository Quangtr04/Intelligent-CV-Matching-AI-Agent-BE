package com.example.intelligent_cv_matching_ai_agent;

import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import com.example.intelligent_cv_matching_ai_agent.service.candidate.resume.ResumePdfExportService;
import com.example.intelligent_cv_matching_ai_agent.service.shared.identity.TokenService;
import com.example.intelligent_cv_matching_ai_agent.dto.response.candidate.resume.ResumeDownloadResponse;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(
    properties = {
        "APP_ENV_FILE=src/test/resources/test.env",
        "app.security.jwt-secret=${random.uuid}${random.uuid}",
        "spring.docker.compose.enabled=false",
        "spring.ai.model.chat=none",
        "spring.ai.model.embedding=none",
        "app.ai.enabled=false",
        "app.jobs.collection.enabled=false",
        "app.jobs.expiration.enabled=false",
        "app.jobs.embedding.enabled=false",
        "app.billing.maintenance-enabled=false",
        "app.mail.enabled=false",
        "app.ocr.enabled=false"}
)
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class ResumeTemplateSelectionIntegrationTests {

    // Template/section integration is independent of the machine's Chromium installation.
    // Real PDF storage/transactions are exercised by ResumePdfPersistenceTests.
    @MockitoBean
    private ResumePdfExportService pdfExports;

    private static final String BASE = "/api/v1/resumes";

    private static final String GENERATION = BASE + "/generation";

    private static final String JD = "Backend developer. Design REST APIs. Java is required; SQL is preferred.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private SqlStore db;

    @Autowired
    private TokenService tokens;

    @Autowired
    private JsonMapper mapper;

    @MockitoBean
    private AiService ai;

    private UUID candidateId;

    private String candidate;

    private String other;

    @BeforeEach
    void identities() {
        reset(ai);
        when(ai.cvTemplateCount()).thenReturn(3);
        candidateId = user();
        candidate = token(candidateId);
        other = token(user());
    }

    @ParameterizedTest
    @ValueSource(strings = {"existing", "pasted", "pdf", "docx"})
    void bothJdSourcesGenerateAnOwnedFactualDraftAndUseNormalSaveAndDownload(
        String source)
        throws Exception {
        UUID layout = generationTemplate();
        when(ai.generate(eq("CV_JD_ANALYSIS"), anyMap())).thenReturn(jdAnalysis(layout));
        Map<String, Object> ranked = new LinkedHashMap<>(order(List.of(1, 0)));
        ranked.put("summary", "Has skills in Java and SQL.");
        ranked.put("awards", List.of(1, 0));
        ranked.put("languages", List.of(1, 0));
        when(ai.generate(eq("CV_BUILD"), anyMap())).thenReturn(ranked);
        Map<String, Object> request = new LinkedHashMap<>(Map.of("language", "vi"));
        if ("existing".equals(source)) {
            request.put(
                "jobId",
                db.insert(
                    "market_job_posts",
                    Map.of(
                        "source_site",
                        "ITVIEC",
                        "job_title",
                        "Published backend title",
                        "role_category",
                        "Backend",
                        "raw_content",
                        JD,
                        "raw_content_hash",
                        UUID.randomUUID().toString(),
                        "status",
                        "ACTIVE"
                    )
                )
            );
        } else if ("pasted".equals(source)) {
            request.put("jdText", JD);
        } else {
            Map<String, Object> extracted = response(
                mvc.perform(multipart(GENERATION + "/extract").file(jdFile(source)).header("Authorization", candidate))
                    .andExpect(status().isOk()).andReturn()
            );
            assertEquals(JD, extracted.get("jd_text"));
            request.put("jdText", extracted.get("jd_text"));
        }
        Map<String, Object> session = startGeneration(request);
        String id = session.get("id").toString();
        assertEquals(JD, session.get("jd_text"));
        if ("existing".equals(source)) {
            assertEquals(session.get("analysis"), startGeneration(request).get("analysis"));
            verify(ai, times(1)).generate(eq("CV_JD_ANALYSIS"), anyMap());
        }
        mvc.perform(get(GENERATION + "/" + id).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(jsonRequest(put(GENERATION + "/" + id + "/template"), Map.of("templateId", layout)))
            .andExpect(status().isOk());
        String expectedPosition = "existing".equals(source) ? "Published backend title" : "Backend developer";
        String oldResumeId = create(layout).get("id").toString();
        mvc.perform(
            get(GENERATION + "/" + id + "/candidate").queryParam("resumeId", oldResumeId)
                .header("Authorization", candidate)
        ).andExpect(status().isOk()).andExpect(jsonPath("$.structured_data.full_name").value("Template Selection Test"))
            .andExpect(jsonPath("$.structured_data.skills").isEmpty())
            .andExpect(jsonPath("$.structured_data.position").value(expectedPosition))
            .andExpect(jsonPath("$.missing_fields[0]").value("summary"));
        Map<String, Object> facts = Map.of(
            "title",
            "Tailored CV",
            "structured_data",
            Map.of(
                "full_name",
                "Forged name",
                "position",
                "Junior Java Engineer",
                "frontend_fields",
                Map.of(
                    "awards",
                    List.of(Map.of("title", "First award"), Map.of("title", "Second award")),
                    "languages",
                    List.of(Map.of("name", "Vietnamese"), Map.of("name", "English"))
                ),
                "skills",
                List.of(Map.of("name", "SQL"), Map.of("name", "Java"))
            )
        );
        Map<String, Object> saved = response(
            mvc.perform(jsonRequest(post(GENERATION + "/" + id + "/generate"), facts)).andExpect(status().isOk())
                .andExpect(jsonPath("$.structured_data.full_name").value("Template Selection Test"))
                .andExpect(jsonPath("$.structured_data.skills[0].name").value("Java"))
                .andExpect(jsonPath("$.structured_data.skills[1].name").value("SQL"))
                .andExpect(jsonPath("$.structured_data.summary").value("Has skills in Java and SQL."))
                .andExpect(jsonPath("$.structured_data.position").value(expectedPosition))
                .andExpect(jsonPath("$.structured_data.frontend_fields.awards[0].title").value("Second award"))
                .andExpect(jsonPath("$.structured_data.frontend_fields.languages[0].name").value("English"))
                .andExpect(jsonPath("$.template_id").value(layout.toString()))
                .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED")).andReturn()
        );
        String resume = saved.get("id").toString();
        mvc.perform(jsonRequest(post(GENERATION + "/" + id + "/generate"), facts)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(resume));
        verify(ai, times(1)).generate(eq("CV_BUILD"), anyMap());
        mvc.perform(jsonRequest(post(BASE + "/" + resume + "/confirm"), Map.of())).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("READY"));
        UUID resumeId = UUID.fromString(resume);
        when(pdfExports.download(resumeId)).thenReturn(
            new ResumeDownloadResponse(
                "%PDF-test".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "tailored.pdf",
                "application/pdf"
            )
        );
        mvc.perform(get(BASE + "/" + resume + "/download").header("Authorization", candidate))
            .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        assertEquals(
            resumeId,
            db.scalar("SELECT resume_id FROM resume_generation_sessions WHERE id=?", UUID.fromString(id))
        );
    }

    @Test
    void emptyJdsAndUnsupportedOrInvalidFilesAreRejectedWithoutCallingAi() throws Exception {
        mvc.perform(jsonRequest(post(GENERATION), Map.of("jdText", "   "))).andExpect(status().isBadRequest());
        for (MockMultipartFile file : List.of(
            new MockMultipartFile("file", "sample.txt", "text/plain", new byte[]{1}),
            new MockMultipartFile("file", "sample.pdf", "application/pdf", new byte[0]),
            new MockMultipartFile("file", "sample.pdf", "application/pdf", new byte[]{1})
        )) {
            mvc.perform(multipart(GENERATION + "/extract").file(file).header("Authorization", candidate))
                .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(ai);
    }

    @Test
    void changingTheTemplateLimitAppliesToNewAnalysesOfTheSameJd() throws Exception {
        var first = generationTemplate();
        var ranked = jdAnalysis(first);
        ranked.put(
            "template_ids",
            List.of(
                first.toString(),
                generationTemplate().toString(),
                generationTemplate().toString(),
                generationTemplate().toString(),
                generationTemplate().toString()
            )
        );
        when(ai.generate(eq("CV_JD_ANALYSIS"), anyMap())).thenReturn(ranked);

        var original = startGeneration(Map.of("jdText", JD));
        assertEquals(3, ((List<?>) original.get("templates")).size());

        when(ai.cvTemplateCount()).thenReturn(5);
        var updated = startGeneration(Map.of("jdText", JD));
        assertEquals(5, ((List<?>) updated.get("templates")).size());
        verify(ai, times(2)).generate(eq("CV_JD_ANALYSIS"), anyMap());
    }

    @Test
    void invalidAiAnalysisAndMissingTemplatesDoNotCreateSessions() throws Exception {
        generationTemplate();
        when(ai.generate(eq("CV_JD_ANALYSIS"), anyMap())).thenReturn(Map.of("job_title", "Unsupported output"));
        mvc.perform(jsonRequest(post(GENERATION), Map.of("jdText", JD))).andExpect(status().isBadGateway());
        db.update("UPDATE resume_templates SET is_active=false");
        mvc.perform(jsonRequest(post(GENERATION), Map.of("jdText", JD))).andExpect(status().isConflict());
        assertEquals(
            0,
            ((Number) db.scalar("SELECT count(*) FROM resume_generation_sessions WHERE user_id=?", candidateId))
                .intValue()
        );
    }

    @Test
    void incompleteIdentityAndFabricatedAiRowsAreRejectedBeforeSaving() throws Exception {
        UUID layout = generationTemplate();
        when(ai.generate(eq("CV_JD_ANALYSIS"), anyMap())).thenReturn(jdAnalysis(layout));
        String id = startGeneration(Map.of("jdText", JD)).get("id").toString();
        mvc.perform(jsonRequest(put(GENERATION + "/" + id + "/template"), Map.of("templateId", layout)))
            .andExpect(status().isOk());
        db.update("UPDATE users SET date_of_birth=NULL WHERE id=?", candidateId);
        Map<String, Object> facts = Map.of(
            "title",
            "Tailored CV",
            "structured_data",
            Map.of("summary", "Built APIs.", "position", "Backend developer")
        );
        mvc.perform(get(GENERATION + "/" + id + "/candidate").header("Authorization", candidate))
            .andExpect(jsonPath("$.missing_identity[0]").value("date_of_birth"));
        mvc.perform(jsonRequest(post(GENERATION + "/" + id + "/generate"), facts)).andExpect(status().isBadRequest());
        verify(ai, never()).generate(eq("CV_BUILD"), anyMap());
        db.update("UPDATE users SET date_of_birth=DATE '2000-03-15' WHERE id=?", candidateId);
        when(ai.generate(eq("CV_BUILD"), anyMap())).thenReturn(order(List.of(Map.of("name", "Made-up skill"))));
        mvc.perform(jsonRequest(post(GENERATION + "/" + id + "/generate"), facts)).andExpect(status().isBadGateway());
        assertNull(db.scalar("SELECT resume_id FROM resume_generation_sessions WHERE id=?", UUID.fromString(id)));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder jsonRequest(
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
        Map<String, Object> payload) {
        return request.header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(payload));
    }

    private Map<String, Object> startGeneration(
        Map<String, Object> request)
        throws Exception {
        return response(mvc.perform(jsonRequest(post(GENERATION), request)).andExpect(status().isOk()).andReturn());
    }

    private UUID generationTemplate() {
        return db.insert(
            "resume_templates",
            Map.of(
                "name",
                "Tailored layout",
                "language",
                "vi",
                "is_active",
                true,
                "html_content",
                "<h1 data-cv-field=\"fullName\"></h1><p data-cv-field=\"contact\"></p>"
                    + "<section data-cv-section=\"summary\"></section>"
            )
        );
    }

    private static Map<String, Object> jdAnalysis(
        UUID templateId) {
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("job_title", "Backend developer");
        analysis.put("company", "");
        analysis.put("job_level", "Junior");
        analysis.put("required_experience", "");
        analysis.put("required_skills", List.of("Java"));
        analysis.put("preferred_skills", List.of("SQL"));
        for (String key : List
            .of("education", "responsibilities", "technical_requirements", "soft_skills", "other_requirements")) {
            analysis.put(key, List.of());
        }
        analysis.put("template_ids", List.of(templateId.toString()));
        return analysis;
    }

    private static Map<String, Object> order(
        List<?> skills) {
        return Map.of(
            "skills",
            skills,
            "experience",
            List.of(),
            "education",
            List.of(),
            "projects",
            List.of(),
            "certifications",
            List.of(),
            "summary_sentences",
            List.of(0)
        );
    }

    private static MockMultipartFile jdFile(
        String extension)
        throws Exception {
        var output = new ByteArrayOutputStream();
        if ("pdf".equals(extension)) {
            try (var pdf = new PDDocument()) {
                var page = new PDPage();
                pdf.addPage(page);
                try (var content = new PDPageContentStream(pdf, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                    content.newLineAtOffset(50, 700);
                    content.showText(JD);
                    content.endText();
                }
                pdf.save(output);
            }
            return new MockMultipartFile("file", "job.pdf", "application/pdf", output.toByteArray());
        }
        try (var document = new XWPFDocument()) {
            document.createParagraph().createRun().setText(JD);
            document.write(output);
        }
        return new MockMultipartFile(
            "file",
            "job.docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            output.toByteArray()
        );
    }

    @Test
    void manualAndGeneratedResumesPersistTheSelectedActiveTemplateAndExposeItsHtml() throws Exception {
        UUID template = template("Selected layout");
        var manual = create(template);
        assertEquals(template.toString(), manual.get("template_id"));
        assertEquals("Selected layout", ((Map<?, ?>) manual.get("template")).get("name"));
        mvc.perform(get(BASE + "/" + manual.get("id")).header("Authorization", candidate)).andExpect(status().isOk())
            .andExpect(jsonPath("$.template.id").value(template.toString()))
            .andExpect(jsonPath("$.template.html_content").value(templateHtml()))
            .andExpect(jsonPath("$.template.layout_config").doesNotExist());
        verifyNoInteractions(ai);

        when(ai.generate(eq("CV_BUILD"), anyMap())).thenReturn(Map.of("summary", "Verified builder facts"));
        mvc.perform(
            post(BASE + "/build").header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(input(template)))
        ).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("AI_BUILDER"))
            .andExpect(jsonPath("$.template_id").value(template.toString()))
            .andExpect(jsonPath("$.template.name").value("Selected layout"));
        verify(ai).generate(eq("CV_BUILD"), argThat(body -> template.toString().equals(body.get("template_id"))));
    }

    @Test
    void disabledTemplateRemainsReadableForTheOwnedResumeButCannotBeNewlySelected() throws Exception {
        UUID template = template("Historical layout");
        String id = create(template).get("id").toString();
        db.update("UPDATE resume_templates SET is_active=false WHERE id=?", template);
        mvc.perform(get(BASE + "/" + id).header("Authorization", candidate)).andExpect(status().isOk())
            .andExpect(jsonPath("$.template_id").value(template.toString()))
            .andExpect(jsonPath("$.template.is_active").value(false))
            .andExpect(jsonPath("$.template.html_content").value(templateHtml()));
        List<?> available = mapper.readValue(
            mvc.perform(get(BASE + "/templates")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(),
            List.class
        );
        assertFalse(available.stream().anyMatch(row -> template.toString().equals(((Map<?, ?>) row).get("id"))));
        mvc.perform(
            post(BASE).header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(input(template)))
        ).andExpect(status().isNotFound());
        select(id, "{\"template_id\":\"" + template + "\"}").andExpect(status().isNotFound());

        select(id, "{\"title\":\"Updated content retains inactive selection\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.template_id").value(template.toString()))
            .andExpect(jsonPath("$.template.is_active").value(false));
        assertEquals(template, db.scalar("SELECT template_id FROM resumes WHERE id=?", UUID.fromString(id)));
    }

    @Test
    void creatingWithoutATemplateAndOmittingItOnEditRetainsTheOptionalContract() throws Exception {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("title", "CV without a selected layout");
        input.put("structured_data", Map.of("summary", "Verified experience"));
        Map<String, Object> created = response(
            mvc.perform(
                post(BASE).header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(input))
            ).andExpect(status().isOk()).andExpect(jsonPath("$.template_id").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.template").value(org.hamcrest.Matchers.nullValue())).andReturn()
        );
        select(created.get("id").toString(), "{\"title\":\"Updated CV without a selected layout\"}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.template_id").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.template").value(org.hamcrest.Matchers.nullValue()));
        verifyNoInteractions(ai);
    }

    @Test
    void missingAndDisabledTemplatesAreRejectedBeforeManualOrAiCreation() throws Exception {
        UUID disabled = template("Disabled layout");
        db.update("UPDATE resume_templates SET is_active=false WHERE id=?", disabled);
        for (UUID template : List.of(disabled, UUID.randomUUID())) {
            for (String path : List.of(BASE, BASE + "/build")) {
                mvc.perform(
                    post(path).header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(input(template)))
                ).andExpect(status().isNotFound());
            }
        }
        assertEquals(0L, db.scalar("SELECT count(*) FROM resumes WHERE user_id=?", candidateId));
        verifyNoInteractions(ai);
    }

    @Test
    void selectingAndClearingOnlyTheTemplatePreservesConfirmedContentVectorsAndRoadmap() throws Exception {
        UUID first = template("First layout"), second = template("Second layout");
        UUID id = UUID.fromString(create(first).get("id").toString());
        mvc.perform(
            post(BASE + "/" + id + "/confirm").header("Authorization", candidate)
                .contentType(MediaType.APPLICATION_JSON).content("{\"is_primary\":true}")
        ).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY"))
            .andExpect(jsonPath("$.is_primary").value(true));
        Map<String, Object> before = db.one("SELECT * FROM resumes WHERE id=?", id);
        double[] vector = new double[1024];
        vector[0] = 1;
        UUID gap = db.insert(
            "gap_analyses",
            Map.of("user_id", candidateId, "resume_id", id, "input_source", "CV", "status", "COMPLETED")
        );
        UUID roadmap = db.insert(
            "roadmaps",
            Map.of("user_id", candidateId, "gap_analysis_id", gap, "title", "Keep this roadmap current")
        );
        UUID analysis = db.insert(
            "resume_analyses",
            Map.of("resume_id", id, "analysis_type", "AI_QUALITY", "summary", "Keep the existing analysis")
        );
        UUID suggestion = db.insert(
            "resume_analysis_suggestions",
            Map.of("analysis_id", analysis, "explanation", "Keep the reviewed suggestion", "accepted", true)
        );
        Map<String, Object> analysisBefore = db.one("SELECT * FROM resume_analyses WHERE id=?", analysis);
        Map<String, Object> suggestionBefore =
            db.one("SELECT * FROM resume_analysis_suggestions WHERE id=?", suggestion);

        select(id.toString(), "{\"template_id\":\"" + second + "\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.template_id").value(second.toString()))
            .andExpect(jsonPath("$.template.name").value("Second layout"));
        assertContentUnchanged(before, id, roadmap);
        assertEquals(analysisBefore, db.one("SELECT * FROM resume_analyses WHERE id=?", analysis));
        assertEquals(suggestionBefore, db.one("SELECT * FROM resume_analysis_suggestions WHERE id=?", suggestion));
        select(id.toString(), "{\"template_id\":null}").andExpect(status().isOk())
            .andExpect(jsonPath("$.template_id").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.template").value(org.hamcrest.Matchers.nullValue()));
        assertContentUnchanged(before, id, roadmap);
        assertEquals(analysisBefore, db.one("SELECT * FROM resume_analyses WHERE id=?", analysis));
        assertEquals(suggestionBefore, db.one("SELECT * FROM resume_analysis_suggestions WHERE id=?", suggestion));
        assertNull(db.scalar("SELECT template_id FROM resumes WHERE id=?", id));
        verifyNoInteractions(ai);

        select(id.toString(), "{\"title\":\"Changed CV facts\",\"template_id\":\"" + first + "\"}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.template_id").value(first.toString()))
            .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED")).andExpect(jsonPath("$.is_primary").value(false));
        assertNotEquals(before.get("content_hash"), db.scalar("SELECT content_hash FROM resumes WHERE id=?", id));
        assertEquals(true, db.scalar("SELECT is_outdated FROM roadmaps WHERE id=?", roadmap));
    }

    @Test
    void selectionEnforcesAuthenticationOwnershipArchiveAndMissingTemplateChecks() throws Exception {
        UUID first = template("Original layout"), second = template("Other layout");
        String id = create(first).get("id").toString();
        String patchBody = "{\"template_id\":\"" + second + "\"}";
        mvc.perform(get(BASE + "/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(patch(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON).content(patchBody))
            .andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/" + id).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(
            patch(BASE + "/" + id).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                .content(patchBody)
        ).andExpect(status().isNotFound());
        select(id, "{\"template_id\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isNotFound());
        assertEquals(first, db.scalar("SELECT template_id FROM resumes WHERE id=?", UUID.fromString(id)));
        mvc.perform(delete(BASE + "/" + id).header("Authorization", candidate)).andExpect(status().isNoContent());
        select(id, patchBody).andExpect(status().isConflict());
        assertEquals(first, db.scalar("SELECT template_id FROM resumes WHERE id=?", UUID.fromString(id)));
        verifyNoInteractions(ai);
    }

    @ParameterizedTest
    @MethodSource("invalidTemplateIds")
    void malformedTemplateSelectionIsRejectedBeforeAnyWrite(
        String value)
        throws Exception {
        UUID template = template("Original layout");
        String id = create(template).get("id").toString();
        select(id, "{\"template_id\":" + value + "}").andExpect(status().isBadRequest());
        assertEquals(template, db.scalar("SELECT template_id FROM resumes WHERE id=?", UUID.fromString(id)));
        verifyNoInteractions(ai);
    }

    private static Stream<String> invalidTemplateIds() {
        return Stream.of("\"invalid\"", "\"\"", "42", "true", "{}", "[]", "\"1-1-1-1-1\"");
    }

    private void assertContentUnchanged(
        Map<String, Object> before,
        UUID id,
        UUID roadmap) {
        Map<String, Object> after = db.one("SELECT * FROM resumes WHERE id=?", id);
        for (String field : List
            .of("content_hash", "structured_data", "raw_content", "title", "language", "status", "is_primary")) {
            assertEquals(before.get(field), after.get(field), field);
        }
        assertEquals(false, db.scalar("SELECT is_outdated FROM roadmaps WHERE id=?", roadmap));
    }

    private org.springframework.test.web.servlet.ResultActions select(
        String id,
        String body)
        throws Exception {
        return mvc.perform(
            patch(BASE + "/" + id).header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                .content(body)
        );
    }

    private Map<String, Object> create(
        UUID template)
        throws Exception {
        return response(
            mvc.perform(
                post(BASE).header("Authorization", candidate).contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(input(template)))
            ).andExpect(status().isOk()).andReturn()
        );
    }

    private Map<String, Object> input(
        UUID template) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("title", "Template selection CV");
        input.put("language", "vi");
        input.put("template_id", template.toString());
        input.put("structured_data", Map.of("summary", "Verified candidate experience"));
        return input;
    }

    private UUID template(
        String name) {
        return db.insert(
            "resume_templates",
            Map.of(
                "name",
                name,
                "language",
                "vi",
                "is_active",
                true,
                "is_trial_enabled",
                true,
                "html_content",
                templateHtml()
            )
        );
    }

    private static String templateHtml() {
        return "<html><head></head><body><h1 data-cv-field=\"fullName\"></h1>"
            + "<section data-cv-section=\"summary\"></section></body></html>";
    }

    private UUID user() {
        return db.insert(
            "users",
            Map.of(
                "email",
                "cv-template-" + UUID.randomUUID() + "@example.test",
                "full_name",
                "Template Selection Test",
                "date_of_birth",
                java.time.LocalDate.of(2000, 3, 15),
                "phone",
                "0912345678",
                "password_hash",
                "test-only-unusable-hash",
                "status",
                "ACTIVE",
                "role",
                "CANDIDATE"
            )
        );
    }

    private String token(
        UUID id) {
        return "Bearer " + tokens.issue(id).get("accessToken");
    }

    private Map<String, Object> response(
        MvcResult result)
        throws Exception {
        return mapper.readValue(result.getResponse().getContentAsString(), Map.class);
    }
}
