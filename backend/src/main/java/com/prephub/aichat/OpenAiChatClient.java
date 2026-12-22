package com.prephub.aichat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * Minimal, self-contained OpenAI Chat Completions client for the topic tutor.
 * Reuses the same settings as AiConfig: prephub.ai.enabled and prephub.ai.openai.{api-key, base-url, model}.
 * The key never leaves the server.
 */
@Component
public class OpenAiChatClient {

    public record Msg(String role, String content) {}

    private final boolean enabled;
    private final String apiKey;
    private final String model;
    private final RestClient http;

    public OpenAiChatClient(@Value("${prephub.ai.enabled:false}") boolean enabled,
                            @Value("${prephub.ai.openai.api-key:}") String apiKey,
                            @Value("${prephub.ai.openai.chat-model:${prephub.ai.openai.model:gpt-4o-mini}}") String model,
                            @Value("${prephub.ai.openai.base-url:https://api.openai.com}") String baseUrl) {
        this.enabled = enabled;
        String k = apiKey == null ? "" : apiKey.trim();
        this.apiKey = "default_value".equals(k) ? "" : k;   // placeholder used in application.yml
        this.model = model;
        // Spring AI's base-url has no /v1 (it appends it itself); this client calls the REST API directly.
        String b = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        baseUrl = b.endsWith("/v1") ? b : b + "/v1";
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(10_000);
        f.setReadTimeout(120_000);
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(f).build();
    }

    public boolean available() { return enabled && !apiKey.isEmpty(); }

    public String model() { return model; }

    public void ensureAvailable() {
        if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "AI is not configured. Set AI_ENABLED=true and OPENAI_API_KEY on the backend, then restart it.");
    }

    @SuppressWarnings("unchecked")
    public String complete(List<Msg> messages, double temperature, int maxTokens) {
        ensureAvailable();
        Map<String, Object> body = Map.of(
            "model", model,
            "temperature", temperature,
            "max_tokens", maxTokens,
            "messages", messages.stream().map(m -> Map.of("role", m.role(), "content", m.content())).toList());
        try {
            Map<String, Object> res = http.post().uri("/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
            List<Map<String, Object>> choices = res == null ? null : (List<Map<String, Object>>) res.get("choices");
            if (choices == null || choices.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned no answer");
            Map<String, Object> msg = (Map<String, Object>) choices.get(0).get("message");
            Object content = msg == null ? null : msg.get("content");
            if (content == null || content.toString().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI returned an empty answer");
            return content.toString().trim();
        } catch (RestClientResponseException e) {
            String reason = switch (e.getStatusCode().value()) {
                case 401 -> "OpenAI rejected the API key (401).";
                case 429 -> "OpenAI rate limit or quota reached (429). Try again shortly.";
                default -> "OpenAI error " + e.getStatusCode().value() + ".";
            };
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, reason);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reach OpenAI: " + e.getMessage());
        }
    }
}
