package com.example.intelligent_cv_matching_ai_agent.config.shared;

import java.io.IOException;
import okhttp3.Interceptor;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.ai.anthropic.http.okhttp.AnthropicHttpClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

@Configuration(proxyBeanMethods = false)
public class GeminiAnthropicCompatibility {

    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    @Bean
    public AnthropicHttpClientBuilderCustomizer geminiAnthropicResponseCustomizer(
        JsonMapper mapper) {
        return builder -> builder.interceptor(chain -> removeUnsignedThinking(chain, mapper));
    }

    private static Response removeUnsignedThinking(
        Interceptor.Chain chain,
        JsonMapper mapper)
        throws IOException {
        Response response = chain.proceed(chain.request());
        ResponseBody body = response.body();
        if (!response.isSuccessful() || body == null || body.contentType() == null
            || !body.contentType().subtype().equalsIgnoreCase("json")
            || !chain.request().url().encodedPath().endsWith("/v1/messages")) {
            return response;
        }

        byte[] bytes = response.peekBody(MAX_RESPONSE_BYTES + 1L).bytes();
        if (bytes.length > MAX_RESPONSE_BYTES) {
            return response;
        }

        byte[] replacement;
        try {
            JsonNode message = mapper.readTree(bytes);
            if (!message.path("model").asString("").startsWith("gemini-")
                || !(message.path("content") instanceof ArrayNode content)) {
                return response;
            }
            boolean hasText = false;
            for (JsonNode block : content) {
                String type = block.path("type").asString("");
                if ("text".equals(type)) {
                    hasText |= !block.path("text").asString("").isBlank();
                } else if (!"thinking".equals(type)) {
                    return response;
                }
            }
            if (!hasText) {
                return response;
            }

            int originalSize = content.size();
            // The Anthropic SDK requires a signature even when the caller only uses the final text.
            for (int i = originalSize - 1; i >= 0; i--) {
                JsonNode block = content.get(i);
                if ("thinking".equals(block.path("type").asString(""))
                    && block.path("signature").asString("").isBlank()) {
                    content.remove(i);
                }
            }
            if (content.size() == originalSize) {
                return response;
            }
            replacement = mapper.writeValueAsBytes(message);
        } catch (JacksonException ignored) {
            return response;
        }

        body.close();
        return response.newBuilder().removeHeader("Content-Length")
            .body(ResponseBody.create(replacement, body.contentType())).build();
    }
}
