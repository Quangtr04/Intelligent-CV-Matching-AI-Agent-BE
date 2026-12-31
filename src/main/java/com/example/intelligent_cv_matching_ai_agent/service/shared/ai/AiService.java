package com.example.intelligent_cv_matching_ai_agent.service.shared.ai;

import com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.ai.AISupportRequest;
import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.repository.shared.ai.AiRepository;
import com.example.intelligent_cv_matching_ai_agent.service.shared.billing.EntitlementService;
import com.example.intelligent_cv_matching_ai_agent.service.guest.identity.GuestAccess;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.AiResponseData;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeTemplateBindings;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.AssessmentQuestionCount;
import com.example.intelligent_cv_matching_ai_agent.util.candidate.learning.AssessmentBatchPlan;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.CvAnalysisLanguage;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.AiRuntimeSettings;
import com.example.intelligent_cv_matching_ai_agent.util.shared.ai.CvSupportResponseSchema;
import com.openai.errors.OpenAIServiceException;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.example.intelligent_cv_matching_ai_agent.util.shared.FlowSupport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The only boundary at which application services call a real model provider.
 */
@Service
public class AiService {

    private static final Logger LOG = LoggerFactory.getLogger(AiService.class);

    private enum GenerationPhase {
        PROVIDER, JSON, VALIDATION
    }

    @Value("${app.assessment.packaged-prompt:false}")
    private boolean packagedAssessmentPrompt;

    @Value("${app.jobs.skill-proficiency.input-cost-per-million:-1}")
    private java.math.BigDecimal proficiencyInputCost = java.math.BigDecimal.valueOf(-1);

    @Value("${app.jobs.skill-proficiency.output-cost-per-million:-1}")
    private java.math.BigDecimal proficiencyOutputCost = java.math.BigDecimal.valueOf(-1);

    private final ObjectProvider<ChatModel> chatModels;

    private final ObjectProvider<AnthropicChatModel> anthropicChatModels;

    private final ObjectProvider<EmbeddingModel> embeddingModels;

    private final ObjectMapper mapper;

    private final AiRepository db;

    private final CurrentUser current;

    private final EntitlementService entitlement;

    private final GuestAccess guests;

    private final AiUsageRecorder usageRecorder;

    private final boolean configured;

    private final String provider;

    private final String chatProvider;

    private final String model;

    private final String embeddingModel;

    private final int embeddingDimensions;

    private String embeddingProvider;

    private final String assessmentModel;

    private final int maxOutputTokens;

    private final int assessmentMaxOutputTokens;

    private final int learningMaxOutputTokens;

    private final double chatTemperature;

    private Duration requestTimeout = Duration.ofMinutes(2);

    private String reasoningEffort = "none";

    private GeminiTokenCounter geminiTokenCounter;

    @Autowired
    public AiService(
        ObjectProvider<ChatModel> chatModels,
        ObjectProvider<AnthropicChatModel> anthropicChatModels,
        ObjectProvider<EmbeddingModel> embeddingModels,
        ObjectMapper mapper,
        AiRepository db,
        CurrentUser current,
        EntitlementService entitlement,
        GuestAccess guests,
        AiUsageRecorder usageRecorder,
        @Value("${app.ai.enabled:false}")
        boolean configured,
        @Value("${app.ai.provider:gemini}")
        String provider,
        @Value("${spring.ai.model.chat:openai}")
        String chatProvider,
        @Value("${spring.ai.openai.chat.model:gemini-4-hydrogen}")
        String model,
        @Value("${app.ai.embedding-model:gemini-embedding-001}")
        String embeddingModel,
        @Value("${app.ai.embedding-dimensions:1024}")
        int embeddingDimensions,
        @Value("${app.ai.max-output-tokens:2000}")
        int maxOutputTokens,
        @Value("${app.ai.assessment-max-output-tokens:12000}")
        int assessmentMaxOutputTokens,
        @Value("${app.ai.learning-max-output-tokens:4000}")
        int learningMaxOutputTokens,
        @Value("${app.ai.assessment-model:gemini-4-hydrogen}")
        String assessmentModel,
        @Value("${spring.ai.openai.chat.temperature:0.2}")
        double chatTemperature) {
        if (!"gemini".equalsIgnoreCase(provider))
            throw new IllegalArgumentException("The supported AI provider is gemini");
        if (embeddingDimensions != 1024)
            throw new IllegalArgumentException("The embedding model must match the vector(1024) database schema");

        this.chatModels = chatModels;
        this.anthropicChatModels = anthropicChatModels;
        this.embeddingModels = embeddingModels;
        this.mapper = mapper;
        this.db = db;
        this.current = current;
        this.configured = configured;
        this.provider = provider.toLowerCase(Locale.ROOT);
        this.chatProvider = chatProvider.toLowerCase(Locale.ROOT);
        this.model = model;
        this.embeddingModel = embeddingModel;
        this.embeddingDimensions = embeddingDimensions;
        this.embeddingProvider = this.provider;
        this.assessmentModel = Objects.requireNonNullElse(assessmentModel, "").strip();
        this.entitlement = entitlement;
        this.guests = guests;
        this.usageRecorder = usageRecorder;
        this.maxOutputTokens = Math.max(256, Math.min(maxOutputTokens, 16000));
        this.assessmentMaxOutputTokens = Math.max(256, Math.min(assessmentMaxOutputTokens, 16000));
        this.learningMaxOutputTokens = Math.max(256, Math.min(learningMaxOutputTokens, 16000));
        this.chatTemperature = Math.max(0, Math.min(chatTemperature, 2));
    }

    public void requireRoadmapAccess() {
        entitlement.requireRoadmapAccess(current.id());
    }

    public boolean enabled() {
        return configured && ("anthropic".equals(chatProvider)
            ? anthropicChatModels.getIfAvailable() != null
            : chatModels.getIfAvailable() != null);
    }

    @Autowired
    public void configureRequestTimeout(
        @Value("${spring.ai.openai.timeout:${app.ai.request-timeout:PT2M}}")
        Duration timeout) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofMinutes(20)) > 0) {
            throw new IllegalArgumentException("AI request timeout must be positive and at most PT20M");
        }
        this.requestTimeout = timeout;
    }

    public boolean embeddingsEnabled() {
        return configured && embeddingModels.getIfAvailable() != null;
    }

    @Autowired
    public void configureReasoningEffort(
        @Value("${app.ai.reasoning-effort:none}")
        String effort) {
        if (!Set.of("none", "minimal", "low", "medium", "high").contains(effort)) {
            throw new IllegalArgumentException("Unsupported AI reasoning effort");
        }
        this.reasoningEffort = effort;
    }

    @Autowired(required = false)
    public void configureGeminiTokenCounter(
        GeminiTokenCounter counter) {
        this.geminiTokenCounter = counter;
    }

    public String provider() {
        return provider;
    }

    public String model() {
        return chatSettings().modelName();
    }

    public String embeddingModel() {
        return embeddingModel;
    }

    @Autowired
    public void configureEmbeddingProvider(
        @Value("${app.ai.embedding-provider:gemini}")
        String provider) {
        this.embeddingProvider = provider.strip().toLowerCase(Locale.ROOT);
    }

    public String embeddingProvider() {
        return embeddingProvider;
    }

    public int embeddingDimensions() {
        return embeddingDimensions;
    }

    public Map<String, Object> runtimeConfiguration() {
        AiRuntimeSettings chat = chatSettings();
        AiRuntimeSettings assessment = assessmentSettings(chat);
        Map<String, Object> embedding = new LinkedHashMap<>();
        embedding.put("configType", "EMBEDDING");
        embedding.put("provider", provider);
        embedding.put("modelName", embeddingModel);
        embedding.put("configuration", Map.of("dimensions", 1024));
        embedding.put("source", "ENVIRONMENT");
        embedding.put("readOnly", true);
        return Map.of(
            "provider",
            provider,
            "chat",
            chat.describe(),
            "assessment",
            assessment.describe(),
            "embedding",
            embedding
        );
    }

    private AiRuntimeSettings chatSettings() {
        return AiRuntimeSettings.resolve(
            "CHAT",
            provider,
            model,
            Map.of(
                "temperature",
                chatTemperature,
                "numPredict",
                maxOutputTokens,
                "cvTemplateCount",
                AiRuntimeSettings.DEFAULT_CV_TEMPLATE_COUNT
            ),
            db.findAiConfigurationsByConfigType(provider)
        );
    }

    private AiRuntimeSettings assessmentSettings(
        AiRuntimeSettings chat) {
        return AiRuntimeSettings.resolve(
            "ASSESSMENT",
            provider,
            assessmentModel.isBlank() ? chat.modelName() : assessmentModel,
            Map.of(
                "temperature",
                0.2,
                "numPredict",
                assessmentMaxOutputTokens,
                "questionCount",
                AssessmentQuestionCount.DEFAULT
            ),
            db.findAiAssessmentConfiguration(provider)
        );
    }

    public int cvTemplateCount() {
        return ((Number) chatSettings().configuration().get("cvTemplateCount")).intValue();
    }

    public int assessmentQuestionCount() {
        return ((Number) assessmentSettings(chatSettings()).configuration().get("questionCount")).intValue();
    }

    private record GenerationSettings(
        String model,
        int outputTokens,
        double temperature
    ) {
    }

    private GenerationSettings generationSettings(
        String feature) {
        AiRuntimeSettings chat = chatSettings();
        boolean assessment = "ASSESSMENT_GENERATE".equals(feature);
        AiRuntimeSettings settings = assessment ? assessmentSettings(chat) : chat;
        int tokens = settings.overrides().containsKey("numPredict") || assessment
            ? ((Number) settings.configuration().get("numPredict")).intValue()
            : outputTokenLimit(feature);
        double temperature = ((Number) settings.configuration().get("temperature")).doubleValue();
        switch (feature) {
            case "CV_ANALYZE", "CV_PROFILE_ALIGNMENT" -> {
                tokens = Math.max(tokens, 4000);
                temperature = 0.0;
            }
            case "JOB_MATCH_RERANK", "JOB_REQUIREMENT_EVIDENCE" -> {
                temperature = 0.0;
                if ("JOB_REQUIREMENT_EVIDENCE".equals(feature))
                    tokens = Math.max(tokens, 4000);
            }
            case "CV_AI_SUPPORT" -> {
                tokens = Math.max(tokens, 2000);
            }
            case "ASSESSMENT_GENERATE", "ROADMAP_GENERATE" -> {
                tokens = Math.max(tokens, 4000);
            }
            default -> {
            }
        }
        return new GenerationSettings(settings.modelName(), tokens, temperature);
    }

    /** Identifies the model and task guidance used by a cached business response. */
    public String cacheFingerprint(
        String feature) {
        GenerationSettings effective = generationSettings(feature);
        Map<String, Object> signature = new LinkedHashMap<>();
        signature.put("version", "ai-response-v1");
        signature.put("feature", feature);
        signature.put("provider", provider);
        signature.put("model", effective.model());
        signature.put("max_output_tokens", effective.outputTokens());
        signature.put("generation_settings", effective);
        signature.put("reasoning_effort", effectiveReasoningEffort(effective.model()));
        if ("CV_ANALYZE".equals(feature)) {
            signature.put("language_policy", CvAnalysisLanguage.VERSION);
            signature.put("output_format", AiResponseData.outputFormat(feature));
        }
        signature.put("schema", AiResponseData.schema(feature));
        signature.put("prompt", db.findAiPromptTemplatesByFeatureCode(feature).orElse(Map.of()));
        return FlowSupport.hash(mapper.writeValueAsString(signature));
    }

    private CandidateAiTaskGate candidateAiTaskGate;

    @org.springframework.beans.factory.annotation.Autowired
    void setCandidateAiTaskGate(
        CandidateAiTaskGate candidateAiTaskGate) {
        this.candidateAiTaskGate = candidateAiTaskGate;
    }

    private <T> T candidateCall(
        String feature,
        java.util.function.Supplier<T> work) {
        return candidateAiTaskGate == null ? work.get() : candidateAiTaskGate.run(feature, work);
    }

    public Map<String, Object> generate(
        String feature,
        Map<String, Object> input) {
        return candidateCall(feature, () -> generateForActor(null, feature, input, null, true));
    }

    public Map<String, Object> generateResumeAts(
        Map<String, Object> input) {
        return candidateCall("CV_ANALYZE", () -> generateForActor(null, "CV_ANALYZE", input, null, false));
    }

    /** Internal worker entry point; the caller must authorize the persisted work owner. */
    public Map<String, Object> generateForUser(
        UUID actor,
        String feature,
        Map<String, Object> input) {
        if (actor == null)
            throw ApiException.badRequest("An AI usage owner is required");

        return candidateAiTaskGate == null
            ? generateForActor(actor, feature, input, null, true)
            : candidateAiTaskGate
                .runForActor(actor, feature, () -> generateForActor(actor, feature, input, null, true));
    }

    public Map<String, Object> generateForGuest(
        String feature,
        Map<String, Object> input,
        UUID guestId) {
        return generateForActor(null, feature, input, guestId, true);
    }

    private Map<String, Object> generateForActor(
        UUID requestedActor,
        String feature,
        Map<String, Object> input,
        UUID guestId,
        boolean validateOutput) {
        if (!enabled())
            throw new ApiException(
                503,
                ("AI is disabled. Configure the AI API key and enable AI_ENABLED in the " + "backend environment.")
            );

        boolean configuredAssessment =
            "ASSESSMENT_GENERATE".equals(feature) && input.containsKey(AssessmentQuestionCount.INPUT_KEY);
        boolean factOrder = "CV_BUILD".equals(feature) && Boolean.TRUE.equals(input.get("fact_order"));
        String schema = configuredAssessment
            || ("JOB_MATCH_RERANK".equals(feature) && Boolean.TRUE.equals(input.get("recommendation_mode")))
                ? mapper.writeValueAsString(AiResponseData.outputFormat(feature, input))
                : AiResponseData.schema(factOrder ? "CV_JD_FACT_ORDER" : feature);
        GenerationSettings effective = generationSettings(feature);
        boolean roadmap = "ROADMAP_GENERATE".equals(feature);
        int roadmapSkills = input.get("allowed_missing_skills") instanceof List<?> skills ? skills.size() : 0;
        int outputTokenLimit = roadmap
            ? Math.max(effective.outputTokens(), (int) Math.min(16000, 512L + 180L * roadmapSkills))
            : effective.outputTokens();
        String effectiveModel = effective.model();
        long started = System.nanoTime();
        int inputTokens = 0, outputTokens = 0;
        UUID reservation = null, guestReservation = null;
        int budget = 0;
        boolean responseReceived = false;
        boolean outputTruncated = false;
        String finishReason = null;
        String output = null;
        GenerationPhase phase = GenerationPhase.PROVIDER;
        UUID actor = requestedActor;

        try {
            boolean applicationReview =
                "CAREER_CHAT".equals(feature) && Boolean.TRUE.equals(input.get("application_review"));
            String promptFeature = applicationReview ? "APPLICATION_REVIEW" : factOrder ? "CV_JD_FACT_ORDER" : feature;
            Map<String, Object> custom = db.findAiPromptTemplatesByFeatureCode(promptFeature).orElse(Map.of());
            String system = (Objects.toString(custom.get("system_prompt"), "") + "\n\n"
                + Objects.toString(custom.get("user_prompt_template"), "")).strip();
            if (configuredAssessment && packagedAssessmentPrompt
                && Boolean.TRUE.equals(input.get("hybrid_assessment"))) {
                String root = "ai-prompts/active/ASSESSMENT_GENERATE/";
                var systemResource = new org.springframework.core.io.ClassPathResource(root + "system.md");
                var userResource = new org.springframework.core.io.ClassPathResource(root + "user.md");
                system = systemResource.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).strip() + "\n\n"
                    + userResource.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).strip();
            }
            if (system.isEmpty())
                throw new ApiException(503, "Configure and activate the " + promptFeature + " prompt in Admin");

            if (configuredAssessment && Boolean.TRUE.equals(input.get("hybrid_assessment"))) {
                system += "\nUse the supplied response_schema for hybrid mappings. "
                    + "Put skill names, levels and evidence in related_skills only. "
                    + "Give each question one PRIMARY skill and at most two SECONDARY skills. "
                    + "Secondary skills must be necessary to answer the question. "
                    + "Use assessment_skills in priority order for distinct PRIMARY coverage before repeating skills.";
                // Server-planned slots: these lines override count rules in the Admin prompt.
                system += "\n\nServer plan (overrides any conflicting count rule above): return exactly "
                    + "question_count questions; the first foundation_question_count are part 1 and the rest part 2 "
                    + "(either part may be empty). The questions at the 1-based positions in "
                    + "multiple_answer_question_numbers have two or three correct labels; every other question "
                    + "has exactly one. Give every skill in required_primary_skills at least one question where it "
                    + "is the PRIMARY skill. Never repeat or paraphrase a question in existing_question_texts.";
                if (input.containsKey("question_slots")) {
                    system +=
                        " Follow question_slots in order. Each entry specifies the exact PRIMARY skill and level. "
                            + "The selected skills limit this round; do not assess other JD skills.";
                }
                if (input.get("batch_plan") instanceof Map<?, ?>) {
                    system += " This request is one slice of a larger assessment; generate only this slice.";
                }
            }

            if (factOrder) {
                system += """

                    Follow response_schema for the output fields. The summary field is an exception to any earlier
                    instruction to return only indices or not to write text. In addition to ranking
                    rows, write a concise 1 to 3 sentence professional summary in response_language. Use only
                    information supplied in candidate_facts, including any summary_sentences the candidate entered.
                    Use the JD only to prioritize relevant facts. Never treat a JD requirement or the target position
                    as candidate experience. Do not invent qualifications, achievements, dates or numbers.
                    """;
            }

            if ("CV_JD_ANALYSIS".equals(feature)) {
                system += "\n\nRank and return up to template_count eligible IDs in template_ids. "
                    + "Use template_count as the limit even if the preceding prompt specifies a different count.";
            }
            boolean templateBindings = ResumeTemplateBindings.FEATURE.equals(feature);
            int suggestionLimit = ResumeTemplateBindings.suggestionLimit(custom.get("max_suggestions"));
            if (templateBindings) {
                system = system.replaceAll(
                    "(?i)\\bReturn (?:at most|up to) \\d+(?: (?:non-overlapping )?(?:suggestions|proposals)"
                        + "(?: in reading order)?)?\\.",
                    ""
                );
                system += "\n\nReturn at most " + suggestionLimit
                    + " suggestions, prioritizing identity and contact fields. "
                    + "Use an empty fragment only when the whole paragraph should be replaced. "
                    + "For partial replacements copy at most 240 characters verbatim. "
                    + "As the only exception to field_keys, if no standard field fits and the row starts with a clear "
                    + "label followed by a colon and a sample value, use custom:<exact label> and bind only the value. "
                    + "Example: Thesis: Efficient routing becomes field custom:Thesis, fragment Efficient routing. "
                    + "Return only the JSON data matching the response schema.";
                if ("docx".equals(input.get("document_format"))) {
                    system += """

                        This document is Word. Each row is a Word paragraph, with slide always zero.
                        Inspect every section. Propose a binding for each supported sample value, including both dates
                        of each date range and every separate role, company, school, degree, major and location.
                        Copy the complete value, including all words, digits and location suffixes such as ", WA".
                        Keep labels, bullets, separators, tabs, and existing {{fields}} outside the replacement.
                        Read tabs and U+FFFC as layout boundaries. Suggest a named custom field when a clear label
                        has a value and no standard field matches, following the rule above.
                        Use unique entry indices by section and reuse the index for fields from the same entry.
                        """;
                }
            }

            Map<String, Object> payload = new LinkedHashMap<>(input);
            if (templateBindings) {
                payload.put("max_suggestions", suggestionLimit);
            }
            payload.put("response_language", AiResponseData.requestedLanguage(input));
            payload.put("response_schema", schema);
            if (configuredAssessment) {
                payload.put("foundation_question_count", AssessmentQuestionCount.foundation(input));
                if (Boolean.TRUE.equals(input.get("hybrid_assessment"))) {
                    payload.put("multiple_answer_question_numbers", AssessmentBatchPlan.multipleAnswerPositions(input));
                    payload.put(
                        "required_primary_skills",
                        input.get("batch_plan") instanceof Map<?, ?> plan
                            ? plan.get("required_primary_skills")
                            : AssessmentBatchPlan.requiredPrimarySkills(input)
                    );
                }
            }
            String userInput = mapper.writeValueAsString(payload);
            if (userInput.length() > 250_000)
                throw ApiException.badRequest("AI input exceeds 250,000 characters");

            String responseSchema = "CV_AI_SUPPORT".equals(feature) || "CV_TEMPLATE_BINDINGS".equals(feature)
                ? mapper.writeValueAsString(AiResponseData.outputFormat(feature, templateBindings ? payload : input))
                : configuredAssessment && Boolean.TRUE.equals(input.get("hybrid_assessment"))
                    // Constrained decoding keeps long question sets valid JSON. Gemini rejects length bounds as
                    // "too many states", so the provider copy omits them; the backend validator still checks them.
                    ? mapper.writeValueAsString(withoutLengthBounds(AiResponseData.outputFormat(feature, input)))
                    : null;
            Prompt prompt = new Prompt(
                List.of(new SystemMessage(system), new UserMessage(userInput)),
                chatOptions(
                    new GenerationSettings(effective.model(), outputTokenLimit, effective.temperature()),
                    responseSchema
                )
            );
            int inputBudget = geminiTokenCounter == null || roadmap || "anthropic".equals(chatProvider)
                ? system.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                    + userInput.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 512
                : geminiTokenCounter.countPrompt(effective.model(), prompt) + 128;
            if (responseSchema != null) {
                // The message counter excludes the response schema. UTF-8 bytes bound its token overhead.
                inputBudget =
                    Math.addExact(inputBudget, responseSchema.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            }
            budget = Math.addExact(inputBudget, outputTokenLimit);

            if ("CV_PROFILE_ALIGNMENT".equals(feature) && budget > 16384) {
                throw ApiException.badRequest(
                    ("CV and career profile are too long for this comparison; shorten the " + "content and try again")
                );
            }

            if (guestId == null) {
                actor = requestedActor == null ? current.id() : requestedActor;
                if (!"ASSESSMENT_GENERATE".equals(feature)) {
                    reservation = entitlement.reserve(actor, feature, budget);
                }
            } else
                guestReservation = guests.reserve(guestId, feature, budget, null);

            ChatResponse response = callChat(feature, prompt);
            responseReceived = response != null;
            if (response == null)
                throw new IllegalStateException("Model returned an empty response");

            if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
                inputTokens =
                    Math.max(0, Objects.requireNonNullElse(response.getMetadata().getUsage().getPromptTokens(), 0));
                outputTokens =
                    Math.max(0, Objects.requireNonNullElse(response.getMetadata().getUsage().getCompletionTokens(), 0));
                int providerTotal =
                    Math.max(0, Objects.requireNonNullElse(response.getMetadata().getUsage().getTotalTokens(), 0));
                outputTokens = Math.max(outputTokens, providerTotal - inputTokens);
            }

            if (response.getResult() == null)
                throw new IllegalStateException("Model returned an empty result");

            finishReason = response.getResult().getMetadata() == null
                ? null
                : response.getResult().getMetadata().getFinishReason();
            outputTruncated = "length".equalsIgnoreCase(finishReason);
            if (outputTruncated && "ROADMAP_GENERATE".equals(feature)) {
                throw new IllegalArgumentException("Roadmap output reached the provider token limit");
            }
            output = response.getResult().getOutput().getText();
            if ("CV_ANALYZE".equals(feature)) {
                LOG.debug(
                    "CV_ANALYZE raw Gemini response: model={}, finish_reason={}, output={}",
                    effectiveModel,
                    response.getResult().getMetadata() == null
                        ? null
                        : response.getResult().getMetadata().getFinishReason(),
                    output
                );
            }
            if (output == null || output.length() > 250_000)
                throw new IllegalArgumentException("Model output is empty or too large");

            phase = GenerationPhase.JSON;
            Map<String, Object> result =
                configuredAssessment ? lenientJson(output) : mapper.readValue(output, Map.class);
            phase = GenerationPhase.VALIDATION;
            if (validateOutput) {
                AiResponseData.validate(promptFeature.equals("APPLICATION_REVIEW") ? feature : promptFeature, result);
                if ("JOB_ATS".equals(feature) && input.containsKey("jd_text"))
                    AiResponseData.validateAtsDimensions(result);
                if ("CV_ANALYZE".equals(feature)) {
                    CvAnalysisLanguage.validate(result);
                }
                if ("CV_AI_SUPPORT".equals(feature)) {
                    CvSupportResponseSchema.validateProposal(result, input);
                }
            }

            result = new LinkedHashMap<>(result);
            if (templateBindings) {
                result.put("_max_suggestions", suggestionLimit);
            }
            result.put(
                "_usage",
                Map.of(
                    "input_tokens",
                    inputTokens,
                    "output_tokens",
                    outputTokens,
                    "total_tokens",
                    inputTokens + outputTokens
                )
            );
            result.put("_model", effectiveModel);
            settle(reservation, guestReservation, budget, inputTokens + outputTokens, responseReceived, true);
            reservation = null;
            guestReservation = null;
            budget = 0;
            logForActor(actor, feature, guestId, inputTokens, outputTokens, started, true, null, effectiveModel);

            return result;
        } catch (ApiException ex) {
            if (reservation != null || guestReservation != null)
                settle(reservation, guestReservation, budget, inputTokens + outputTokens, responseReceived, false);

            throw ex;
        } catch (Exception ex) {
            if (reservation != null || guestReservation != null)
                settle(reservation, guestReservation, budget, inputTokens + outputTokens, responseReceived, false);

            if ("ASSESSMENT_GENERATE".equals(feature) && responseReceived) {
                String stripped = output == null ? "" : output.strip();
                LOG.warn(
                    ("Assessment response rejected: model={}, phase={}, finish_reason={}, output_chars={}, "
                        + "starts_with_object={}, ends_with_object={}, starts_with_code_fence={}, exception_type={}"),
                    effectiveModel,
                    phase,
                    finishReason,
                    output == null ? 0 : output.length(),
                    stripped.startsWith("{"),
                    stripped.endsWith("}"),
                    stripped.startsWith("```"),
                    ex.getClass().getSimpleName()
                );
                LOG.warn(
                    "Assessment rejected provider output: {}",
                    output == null ? null : output.replace("\r", "\\r").replace("\n", "\\n")
                );
            }

            boolean timedOut = timedOut(ex);
            String reason = timedOut
                ? "AI model request timed out"
                : outputTruncated
                    ? "AI model output reached its token limit before finishing"
                    : generationFailure(feature, phase, ex);
            LOG.warn(
                ("AI generation failed: feature={}, model={}, phase={}, reason={}, "
                    + "input_tokens={}, output_tokens={}"),
                feature,
                effectiveModel,
                phase,
                reason,
                inputTokens,
                outputTokens
            );
            logForActor(actor, feature, guestId, inputTokens, outputTokens, started, false, reason, effectiveModel);
            if (timedOut) {
                throw new ApiException(
                    504,
                    ("The AI provider exceeded its generation time limit. The request was "
                        + "not automatically retried.")
                );
            }
            if (outputTruncated) {
                if (roadmap)
                    throw new OutputTruncated();
                throw new ApiException(
                    502,
                    "The AI model reached its output token limit before completing the result. "
                        + "Check the output-token settings. The request was not automatically retried."
                );
            }
            if ("CV_AI_SUPPORT".equals(feature) && phase == GenerationPhase.VALIDATION) {
                throw new ApiException(502, "AI CV support returned an invalid proposal. Please try again.");
            }
            if (configuredAssessment && Boolean.TRUE.equals(input.get("hybrid_assessment"))
                && (phase == GenerationPhase.JSON || phase == GenerationPhase.VALIDATION)) {
                throw new InvalidAssessmentOutput();
            }
            ApiException providerFailure = providerFailure(ex);
            if (providerFailure != null) {
                throw providerFailure;
            }
            throw new ApiException(
                502,
                ("AI provider failed or returned an invalid result. Retry the request "
                    + "or check provider configuration.")
            );
        }
    }

    private ChatOptions chatOptions(
        GenerationSettings effective,
        String responseSchema) {
        if ("anthropic".equals(chatProvider)) {
            AnthropicChatOptions.Builder builder =
                AnthropicChatOptions.builder().model(effective.model()).maxTokens(effective.outputTokens())
                    .temperature(effective.temperature()).timeout(requestTimeout).maxRetries(0);
            if (responseSchema != null) {
                builder.outputSchema(responseSchema);
            }
            return builder.build();
        }

        var format = OpenAiChatModel.ResponseFormat.builder();
        if (responseSchema == null) {
            format.type(OpenAiChatModel.ResponseFormat.Type.JSON_OBJECT);
        } else {
            format.type(OpenAiChatModel.ResponseFormat.Type.JSON_SCHEMA).jsonSchema(responseSchema).strict(true);
        }
        // Set timeout per request because SDK option defaults override the client timeout.
        return OpenAiChatOptions.builder().model(effective.model()).maxTokens(effective.outputTokens())
            .temperature(effective.temperature()).timeout(requestTimeout).maxRetries(0)
            .reasoningEffort(effectiveReasoningEffort(effective.model())).responseFormat(format.build()).build();
    }

    /** Gemini 3+ cannot disable thinking; retain the smallest supported effort for its model family. */
    private String effectiveReasoningEffort(
        String model) {
        if ("gemini".equals(provider) && "none".equals(reasoningEffort)
            && (model.startsWith("gemini-3") || model.startsWith("gemini-4"))) {
            return model.startsWith("gemini-3") && model.contains("flash") ? "minimal" : "low";
        }
        return reasoningEffort;
    }

    private EmbeddingOptions embeddingOptions() {
        return OpenAiEmbeddingOptions.builder().model(embeddingModel).dimensions(1024).timeout(requestTimeout)
            .encodingFormat(OpenAiEmbeddingOptions.EncodingFormat.FLOAT).maxRetries(0).build();
    }

    private int outputTokenLimit(
        String feature) {
        return switch (feature) {
            case "ASSESSMENT_GENERATE" -> assessmentMaxOutputTokens;
            case "ROADMAP_GENERATE", "JD_SKILL_PROFICIENCY" -> learningMaxOutputTokens;
            case "CV_PROFILE_ALIGNMENT" -> 4000;
            case "CV_ANALYZE" -> Math.max(4000, maxOutputTokens);
            default -> maxOutputTokens;
        };
    }

    private static String generationFailure(
        String feature,
        GenerationPhase phase,
        Exception failure) {
        if (phase == GenerationPhase.JSON) {
            return "AI model returned invalid JSON";
        }
        if (phase == GenerationPhase.VALIDATION) {
            // The CV validator only emits fixed field/rubric descriptions, never CV text or provider content.
            if (("CV_ANALYZE".equals(feature) || "CV_AI_SUPPORT".equals(feature))
                && failure instanceof IllegalArgumentException) {
                return "AI model structured-output validation failed: " + failure.getMessage();
            }
            return "AI model structured-output validation failed";
        }
        int status = providerStatus(failure);
        if (status > 0) {
            return "AI provider returned HTTP " + status;
        }
        return "AI provider request failed (" + failure.getClass().getSimpleName() + ")";
    }

    public static final class OutputTruncated extends ApiException {

        public OutputTruncated() {
            super(502, "The AI model reached its output token limit before completing the result.");
        }
    }

    public static final class ProviderUnavailable extends ApiException {

        public ProviderUnavailable() {
            super(503, "The AI provider is temporarily unavailable (HTTP 503). Please try again later.");
        }
    }

    private static Object withoutLengthBounds(
        Object schema) {
        if (schema instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach(
                (
                    key,
                    value) -> {
                    if (!List.of("minLength", "maxLength", "minItems", "maxItems").contains(key.toString())) {
                        copy.put(key.toString(), withoutLengthBounds(value));
                    }
                }
            );
            return copy;
        }
        if (schema instanceof List<?> list) {
            return list.stream().map(AiService::withoutLengthBounds).toList();
        }
        return schema;
    }

    /** Accepts a JSON object wrapped in a Markdown fence or short prose, which models sometimes add. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> lenientJson(
        String output) {
        try {
            return mapper.readValue(output, Map.class);
        } catch (RuntimeException direct) {
            int start = output.indexOf('{');
            int end = output.lastIndexOf('}');
            if (start < 0 || end <= start) {
                LOG.warn("AI JSON output could not be parsed: length={}, start={}", output.length(), sample(output));
                throw direct;
            }
            try {
                return mapper.readValue(output.substring(start, end + 1), Map.class);
            } catch (RuntimeException wrapped) {
                LOG.warn(
                    "AI JSON output could not be parsed: length={}, error={}, start={}, end={}",
                    output.length(),
                    wrapped.getMessage(),
                    sample(output),
                    sample(output.substring(Math.max(0, output.length() - 300)))
                );
                throw direct;
            }
        }
    }

    private static String sample(
        String value) {
        return value.substring(0, Math.min(value.length(), 300)).replaceAll("\\s+", " ");
    }

    private ChatResponse callChat(
        String feature,
        Prompt prompt) {
        ChatModel model = "anthropic".equals(chatProvider) ? anthropicChatModels.getObject() : chatModels.getObject();
        // Gemini answers "high demand" spikes with HTTP 503 before generating anything; long jobs retry briefly.
        int retries = "ROADMAP_GENERATE".equals(feature) ? 2 : "ASSESSMENT_GENERATE".equals(feature) ? 3 : 0;
        for (int attempt = 0;; attempt++) {
            try {
                return model.call(prompt);
            } catch (RuntimeException failure) {
                if (attempt >= retries || providerStatus(failure) != 503)
                    throw failure;
                long delayMs = (2000L << attempt) + ThreadLocalRandom.current().nextLong(500);
                LOG.info(
                    "AI provider returned HTTP 503 for {}; retry {} of {} in {} ms",
                    feature,
                    attempt + 1,
                    retries,
                    delayMs
                );
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw failure;
                }
            }
        }
    }

    private static int providerStatus(
        Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
            if (cause instanceof OpenAIServiceException provider) {
                return provider.statusCode();
            }
            if (cause instanceof RestClientResponseException response) {
                return response.getStatusCode().value();
            }
        }
        return 0;
    }

    private static ApiException providerFailure(
        Throwable failure) {
        int status = providerStatus(failure);
        if (status == 400 || status == 401 || status == 403 || status == 404) {
            return new ApiException(
                502,
                "The AI provider rejected the request (HTTP " + status + "). "
                    + ("Check AI model and request configuration. The request was not " + "automatically retried.")
            );
        }
        if (status == 429) {
            // Platform/provider limits must not be confused with the candidate's application quota (HTTP 429).
            return new ApiException(
                503,
                ("The AI provider has reached its request or token limit. Please try "
                    + "again later. The request was not automatically retried.")
            );
        }
        if (status == 503) {
            return new ProviderUnavailable();
        }
        if (status >= 500) {
            return new ApiException(
                502,
                "The AI provider returned an internal error (HTTP " + status + "). Please try again later. "
                    + "The request was not automatically retried."
            );
        }
        return null;
    }

    private static boolean timedOut(
        Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
            if (cause instanceof java.net.http.HttpTimeoutException || cause instanceof java.net.SocketTimeoutException
                || (cause instanceof java.io.InterruptedIOException
                    && "timeout".equalsIgnoreCase(cause.getMessage()))) {
                return true;
            }
        }
        return false;
    }

    public float[] embed(
        String text) {
        return candidateCall("EMBEDDING", () -> embedForActor(null, text));
    }

    public float[] embedForUser(
        UUID actor,
        String text) {
        if (actor == null)
            throw ApiException.badRequest("An AI usage owner is required");

        return candidateAiTaskGate == null
            ? embedForActor(actor, text)
            : candidateAiTaskGate.runForActor(actor, "EMBEDDING", () -> embedForActor(actor, text));
    }

    private float[] embedForActor(
        UUID requestedActor,
        String text) {
        if (!embeddingsEnabled())
            throw new ApiException(503, "Embedding provider is disabled.");
        if (text == null || text.isBlank())
            throw ApiException.badRequest("Text to embed is required");
        if (text.length() > 200_000)
            throw ApiException.badRequest("Text to embed exceeds 200,000 characters");

        long started = System.nanoTime();
        UUID actor = requestedActor == null ? current.id() : requestedActor;
        int budget;
        try {
            budget = geminiTokenCounter == null
                ? text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 128
                : geminiTokenCounter.countText(embeddingModel, text) + 32;
        } catch (RestClientResponseException failure) {
            ApiException providerFailure = providerFailure(failure);
            if (providerFailure == null) {
                throw failure;
            }
            logForUser(
                actor,
                "EMBEDDING",
                null,
                0,
                0,
                started,
                false,
                "AI provider returned HTTP " + providerStatus(failure),
                embeddingModel
            );
            throw providerFailure;
        }
        UUID reservation = entitlement.reserve(actor, "EMBEDDING", budget);
        int tokens = 0;
        boolean received = false;

        try {
            EmbeddingResponse response =
                embeddingModels.getObject().call(new EmbeddingRequest(List.of(text), embeddingOptions()));
            received = response != null;
            if (response == null)
                throw new IllegalStateException("Embedding model returned no response");

            if (response.getMetadata() != null && response.getMetadata().getUsage() != null)
                tokens =
                    Math.max(tokens, Objects.requireNonNullElse(response.getMetadata().getUsage().getTotalTokens(), 0));

            if (tokens == 0 && geminiTokenCounter != null) {
                tokens = geminiTokenCounter.countText(embeddingModel, text);
            }

            if (response.getResult() == null || response.getResult().getOutput() == null)
                throw new IllegalStateException("Embedding model returned an empty result");

            float[] vector = response.getResult().getOutput();
            FlowSupport.vector(vector);
            double squaredNorm = 0;
            for (float value : vector) {
                squaredNorm += (double) value * value;
            }
            if (squaredNorm == 0) {
                throw new IllegalStateException("Embedding provider returned a zero vector");
            }
            double norm = Math.sqrt(squaredNorm);
            vector = vector.clone();
            for (int index = 0; index < vector.length; index++) {
                vector[index] /= norm;
            }

            settle(reservation, null, budget, tokens, received, true);
            reservation = null;
            logForUser(actor, "EMBEDDING", null, tokens, 0, started, true, null, embeddingModel);

            return vector;
        } catch (Exception ex) {
            if (reservation != null)
                settle(reservation, null, budget, tokens, received, false);

            logForUser(
                actor,
                "EMBEDDING",
                null,
                tokens,
                0,
                started,
                false,
                providerStatus(ex) > 0
                    ? "AI provider returned HTTP " + providerStatus(ex)
                    : "Embedding provider failed or returned incompatible dimensions",
                embeddingModel
            );
            ApiException providerFailure = providerFailure(ex);
            if (providerFailure != null) {
                throw providerFailure;
            }
            throw new ApiException(502, "AI embedding failed or returned a vector incompatible with vector(1024).");
        }
    }

    private void settle(
        UUID reservation,
        UUID guestReservation,
        int budget,
        int actual,
        boolean responded,
        boolean success) {
        // Missing provider usage must not grant free repeated calls. Keep the bounded
        // reservation charged.
        int consumed = responded ? (actual > 0 ? Math.min(actual, budget) : budget) : 0;

        if (guestReservation != null)
            guests.settle(guestReservation, consumed, success);
        else if (reservation != null) {
            if (responded)
                entitlement.complete(reservation, consumed);
            else
                entitlement.cancel(reservation);
        }
    }

    private void logForActor(
        UUID actor,
        String feature,
        UUID guestId,
        int in,
        int out,
        long started,
        boolean success,
        String error,
        String usedModel) {
        UUID userId = actor;

        if (userId == null && guestId == null) {
            try {
                userId = current.id();
            } catch (ApiException ignored) {
            }
        }

        logForUser(userId, feature, guestId, in, out, started, success, error, usedModel);
    }

    private void logForUser(
        UUID userId,
        String feature,
        UUID guestId,
        int in,
        int out,
        long started,
        boolean success,
        String error,
        String usedModel) {
        Map<String, Object> fields = new LinkedHashMap<>();

        fields.put("user_id", userId);
        fields.put("guest_session_id", guestId);
        fields.put("feature_code", feature);
        fields.put("provider", provider);
        fields.put("model_name", usedModel);
        fields.put("input_tokens", in);
        fields.put("output_tokens", out);
        fields.put("total_tokens", in + out);
        fields.put("latency_ms", (System.nanoTime() - started) / 1_000_000);
        fields.put("success", success);
        fields.put("error_message", error);

        if ("JD_SKILL_PROFICIENCY".equals(feature) && proficiencyInputCost != null && proficiencyOutputCost != null
            && proficiencyInputCost.signum() >= 0 && proficiencyOutputCost.signum() >= 0) {
            fields.put(
                "estimated_cost",
                proficiencyInputCost.multiply(java.math.BigDecimal.valueOf(in))
                    .add(proficiencyOutputCost.multiply(java.math.BigDecimal.valueOf(out))).movePointLeft(6)
            );
        }
        usageRecorder.record(fields);
    }

    public static final class InvalidAssessmentOutput extends ApiException {

        private InvalidAssessmentOutput() {
            super(502, "AI assessment response is invalid JSON or does not match its schema");
        }
    }

}
