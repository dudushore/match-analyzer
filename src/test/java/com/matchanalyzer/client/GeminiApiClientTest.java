package com.matchanalyzer.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matchanalyzer.dto.RiotMatchResponseDTO;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GeminiApiClientTest {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mockModeReturnsContingencyTipsAndValidScreenshotJson() throws Exception {
        GeminiApiClient client = new GeminiApiClient(
                new RestTemplateBuilder(), objectMapper, "mock_key", BASE_URL,
                "gemini-3.5-flash", List.of("gemini-3.8-flash"));

        String tips = client.generateTacticalTips(new RiotMatchResponseDTO(20, 12, 28.0, "Jett"));
        assertTrue(tips.startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
        assertTrue(tips.contains("Jett"));

        String json = client.analyzeMatchScreenshot(new byte[]{1, 2, 3}, "image/png", "dudushore#22790");
        JsonNode node = objectMapper.readTree(json);
        assertEquals("dudushore#22790", node.path("playerNick").asText());
        assertTrue(node.path("aiTacticalTips").asText().startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
    }

    @Test
    void fallsBackToSecondaryModelWhenPrimaryReturns503() {
        AtomicReference<MockRestServiceServer> serverRef = new AtomicReference<>();
        RestTemplateBuilder builder = new RestTemplateBuilder()
                .customizers(rt -> serverRef.set(MockRestServiceServer.bindTo(rt).build()));

        GeminiApiClient client = new GeminiApiClient(
                builder, objectMapper, "real-key-test", BASE_URL,
                "gemini-3.5-flash", List.of("gemini-3.8-flash"));

        serverRef.get().expect(requestTo(BASE_URL + "/models/gemini-3.5-flash:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "real-key-test"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        String okBody = """
                {
                  "modelVersion": "gemini-3.8-flash",
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "1. Dica um\\n2. Dica dois\\n3. Dica tres" }
                        ]
                      }
                    }
                  ]
                }
                """;
        serverRef.get().expect(requestTo(BASE_URL + "/models/gemini-3.8-flash:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(okBody, MediaType.APPLICATION_JSON));

        String tips = client.generateTacticalTips(new RiotMatchResponseDTO(19, 14, 24.5, "Sova"));

        serverRef.get().verify();
        assertFalse(tips.startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
        assertTrue(tips.contains("1. Dica um"));
    }

    @Test
    void activatesContingencyModeWhenAllModelsReturn503() throws Exception {
        AtomicReference<MockRestServiceServer> serverRef = new AtomicReference<>();
        RestTemplateBuilder builder = new RestTemplateBuilder()
                .customizers(rt -> serverRef.set(MockRestServiceServer.bindTo(rt).build()));

        GeminiApiClient client = new GeminiApiClient(
                builder, objectMapper, "real-key-test", BASE_URL,
                "gemini-3.5-flash", List.of("gemini-3.8-flash"));

        serverRef.get().expect(requestTo(BASE_URL + "/models/gemini-3.5-flash:generateContent"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        serverRef.get().expect(requestTo(BASE_URL + "/models/gemini-3.8-flash:generateContent"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        String tips = client.generateTacticalTips(new RiotMatchResponseDTO(15, 15, 20.0, "Cypher"));

        serverRef.get().verify();
        assertTrue(tips.startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
    }
}
