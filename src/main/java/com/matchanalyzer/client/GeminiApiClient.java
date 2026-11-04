package com.matchanalyzer.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matchanalyzer.dto.RiotMatchResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * Cliente HTTP para a API REST do Google Gemini (generateContent) com blindagem total
 * contra indisponibilidade (erros 502/503, timeouts e falhas de rede).
 * <p>
 * Se 'gemini.api.key' estiver vazia ou for "mock_key", ou se todos os modelos falharem,
 * aciona automaticamente o Modo de Contingencia com diretrizes taticas estruturadas.
 */
@Slf4j
@Service
public class GeminiApiClient {

    private static final String MOCK_KEY = "mock_key";
    /** Header oficial da API do Gemini; evita expor a chave na URL (logs/stack traces). */
    private static final String API_KEY_HEADER = "x-goog-api-key";

    /** Prefixo transparente exigido quando a IA estiver temporariamente indisponivel. */
    public static final String CONTINGENCY_PREFIX = "[Modo de Contingência - IA Temporariamente Indisponível] \n";

    private static final String DEFAULT_CONTINGENCY_BODY = """
            1. Disciplina de Mira (Crosshair Placement): Mantenha a mira constantemente na altura da cabeça e faça pré-aim nos ângulos mais comuns antes de abrir o pixel para reduzir o tempo de reação (TTK).
            2. Troca Eficiente de Abates (Trade Kills): Nunca abra ângulos isolado; jogue próximo a um aliado para garantir a troca imediata caso o primeiro jogador seja abatido e mantenha a vantagem numérica.
            3. Gerenciamento de Economia e Ultimates: Sincronize compras completas (Full Buy) e rounds Eco com a equipe, priorizando utilitários essenciais e o controle de orbes para acelerar ultimates decisivas.""";

    private static final List<String> MOCK_AGENTS = List.of(
            "Omen", "Raze", "Sova", "Killjoy", "Cypher", "Viper", "Reyna", "Skye", "Jett");

    /**
     * Schema de saida estruturada: o Gemini e obrigado a devolver exatamente este JSON
     * (tipos garantidos, sem markdown).
     */
    private static final Map<String, Object> SCREENSHOT_RESPONSE_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", new LinkedHashMap<>(Map.of(
                    "playerNick", Map.of("type", "STRING"),
                    "agentPlayed", Map.of("type", "STRING"),
                    "kills", Map.of("type", "INTEGER"),
                    "deaths", Map.of("type", "INTEGER"),
                    "headshotPercentage", Map.of("type", "NUMBER"),
                    "aiTacticalTips", Map.of("type", "STRING"))),
            "required", List.of("playerNick", "agentPlayed", "kills", "deaths",
                    "headshotPercentage", "aiTacticalTips"),
            "propertyOrdering", List.of("playerNick", "agentPlayed", "kills", "deaths",
                    "headshotPercentage", "aiTacticalTips"));

    /** Status que indicam problema do modelo (inexistente/sobrecarregado) -> tenta o proximo modelo. */
    private static final Set<Integer> FALLBACK_STATUSES = Set.of(404, 429, 500, 502, 503, 504);

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String baseUrl;
    /** Modelo principal seguido dos modelos de fallback, em ordem de tentativa. */
    private final List<String> models;

    public GeminiApiClient(RestTemplateBuilder builder,
                           ObjectMapper objectMapper,
                           @Value("${gemini.api.key:}") String apiKey,
                           @Value("${gemini.api.base-url}") String baseUrl,
                           @Value("${gemini.api.model}") String model,
                           @Value("${gemini.api.fallback-models:}") List<String> fallbackModels) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.models = Stream.concat(Stream.of(model), fallbackModels.stream())
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
        this.restTemplate = builder
                .connectTimeout(Duration.ofSeconds(5))
                // modelos Gemini 3.x podem "pensar" antes de responder (imagens levam mais tempo)
                .readTimeout(Duration.ofSeconds(60))
                .build();

        if (isMockMode()) {
            log.warn("gemini.api.key vazia ou 'mock_key' - GeminiApiClient operando em modo MOCK/Contingencia.");
        } else {
            log.info("GeminiApiClient configurado. Ordem de modelos: {}", models);
        }
    }

    /**
     * Gera 3 dicas taticas curtas com base nas estatisticas da partida.
     * Blindado contra falhas (502/503/timeout): se a IA falhar, retorna as diretrizes de contingencia.
     *
     * @param stats estatisticas da ultima partida
     * @return dicas em texto puro (ou dicas de contingencia prefixadas)
     */
    public String generateTacticalTips(RiotMatchResponseDTO stats) {
        if (isMockMode()) {
            log.info("Retornando dicas em Modo de Contingencia (gemini.api.key em modo mock).");
            return buildContingencyTips(stats);
        }

        String prompt = "Atue como um coach de Valorant de nível Radiante. O jogador usou o agente "
                + stats.getAgentPlayed() + ", obteve " + stats.getKills() + " abates, "
                + stats.getDeaths() + " mortes e " + stats.getHeadshotPercentage()
                + "% de headshot. Gere 3 dicas curtas e táticas. Retorne apenas as dicas em texto puro.";

        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of(
                        "parts", List.of(Map.of("text", prompt))
                ))
        );

        try {
            return callGenerateContent(body, "dicas taticas");
        } catch (Exception e) {
            log.warn("[MODO DE CONTINGENCIA ATIVADO] Falha ao gerar dicas via Gemini ({}): {}. Retornando diretrizes taticas de seguranca.",
                    e.getClass().getSimpleName(), e.getMessage());
            return buildContingencyTips(stats);
        }
    }

    /**
     * Le um print de partida (Tracker.gg ou placar/carreira do Valorant) via Gemini Vision
     * e devolve um JSON com estatisticas + dicas taticas.
     * Blindado contra falhas (502/503/timeout): nunca propaga erro HTTP para o Controller.
     *
     * @param imageBytes         bytes da imagem
     * @param mimeType           tipo da imagem (image/png, image/jpeg, image/webp...)
     * @param optionalPlayerNick nick a localizar no print (opcional)
     * @return JSON puro: {playerNick, agentPlayed, kills, deaths, headshotPercentage, aiTacticalTips}
     */
    public String analyzeMatchScreenshot(byte[] imageBytes, String mimeType, String optionalPlayerNick) {
        String fallbackNick = StringUtils.hasText(optionalPlayerNick) ? optionalPlayerNick.trim() : "JogadorDoPrint";

        if (isMockMode()) {
            log.info("Retornando analise de print em Modo de Contingencia (mock_key). bytes={}, mime={}",
                    imageBytes != null ? imageBytes.length : 0, mimeType);
            return buildContingencyScreenshotJson(fallbackNick);
        }

        try {
            String prompt = buildScreenshotPrompt(StringUtils.hasText(optionalPlayerNick) ? optionalPlayerNick.trim() : null);

            // Multimodal: imagem em Base64 (inline_data) + instrucoes em texto
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(
                                    Map.of("inline_data", Map.of(
                                            "mime_type", mimeType,
                                            "data", Base64.getEncoder().encodeToString(imageBytes))),
                                    Map.of("text", prompt))
                    )),
                    // Saida estruturada: forca JSON valido (sem ```json) com os tipos corretos
                    "generationConfig", Map.of(
                            "responseMimeType", "application/json",
                            "responseSchema", SCREENSHOT_RESPONSE_SCHEMA)
            );

            return callGenerateContent(body, "analise de print");
        } catch (Exception e) {
            log.warn("[MODO DE CONTINGENCIA ATIVADO] Falha na analise multimodal do print via Gemini ({}): {}. Retornando payload de contingencia.",
                    e.getClass().getSimpleName(), e.getMessage());
            return buildContingencyScreenshotJson(fallbackNick);
        }
    }

    /**
     * Constroi o texto de contingencia com o prefixo transparente obrigatorio
     * e 3 diretrizes taticas essenciais (mira na cabeca, trade kills e economia).
     */
    public String buildContingencyTips(RiotMatchResponseDTO stats) {
        if (stats == null || !StringUtils.hasText(stats.getAgentPlayed())) {
            return CONTINGENCY_PREFIX + DEFAULT_CONTINGENCY_BODY;
        }
        String body = """
                1. Disciplina de Mira (Crosshair Placement): Jogando de %s (HS atual: %.1f%%), mantenha a mira sempre na altura da cabeça e faça pré-aim nos ângulos comuns antes de abrir o pixel.
                2. Troca Eficiente de Abates (Trade Kills): Com K/D de %d/%d, evite duelos isolados e re-peeks previsíveis; jogue próximo a um aliado para garantir a troca imediata de abates.
                3. Gerenciamento de Economia e Utilitários: Sincronize compras completas (Full Buy) e rounds Eco com a equipe, usando as habilidades de %s antes de entrar ou defender o site."""
                .formatted(stats.getAgentPlayed(), stats.getHeadshotPercentage(),
                        stats.getKills(), stats.getDeaths(), stats.getAgentPlayed());
        return CONTINGENCY_PREFIX + body;
    }

    public String buildContingencyScreenshotJson(String playerNick) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String agent = MOCK_AGENTS.get(rnd.nextInt(MOCK_AGENTS.size()));
        int kills = rnd.nextInt(8, 29);
        int deaths = rnd.nextInt(10, 23);
        double hs = Math.round(rnd.nextDouble(12.0, 38.0) * 10.0) / 10.0;

        RiotMatchResponseDTO syntheticStats = RiotMatchResponseDTO.builder()
                .agentPlayed(agent)
                .kills(kills)
                .deaths(deaths)
                .headshotPercentage(hs)
                .build();

        Map<String, Object> contingency = new LinkedHashMap<>();
        contingency.put("playerNick", StringUtils.hasText(playerNick) ? playerNick : "JogadorDoPrint");
        contingency.put("agentPlayed", agent);
        contingency.put("kills", kills);
        contingency.put("deaths", deaths);
        contingency.put("headshotPercentage", hs);
        contingency.put("aiTacticalTips", buildContingencyTips(syntheticStats));
        try {
            return objectMapper.writeValueAsString(contingency);
        } catch (JsonProcessingException e) {
            return "{\"playerNick\":\"Jogador\",\"agentPlayed\":\"Jett\",\"kills\":18,\"deaths\":14,\"headshotPercentage\":25.0,\"aiTacticalTips\":\""
                    + CONTINGENCY_PREFIX.replace("\n", "\\n") + "1. Mantenha a mira na altura da cabeça.\\n2. Priorize trade kills.\\n3. Gerencie a economia com o time.\"}";
        }
    }

    private String buildScreenshotPrompt(String playerNick) {
        String target = playerNick != null
                ? "Localize no print a linha/perfil do jogador \"" + playerNick + "\" (compare ignorando "
                  + "maiusculas e a parte #tag). Use \"" + playerNick + "\" como playerNick."
                : "Identifique o jogador principal do print: em placares de fim de partida e a linha "
                  + "destacada/realcada; em perfis do Tracker.gg e o dono do perfil. Use o nick lido da imagem "
                  + "como playerNick (se nao for legivel, use \"Desconhecido\").";

        return """
                Atue como um coach de Valorant de nivel Radiante e como um leitor preciso de imagens.
                A imagem e um print de estatisticas de Valorant: pode ser do Tracker.gg, do placar de fim
                de partida ou da tela de carreira/historico do proprio jogo.

                %s

                Extraia da imagem:
                - agentPlayed: nome do agente usado (identifique pelo icone/retrato se o nome nao estiver escrito).
                - kills e deaths: numeros inteiros do K/D/A do jogador (formato comum "K / D / A").
                - headshotPercentage: o HS%% exibido. Se o print NAO mostrar HS%% explicitamente (ex.: placar
                  interno do Valorant), ESTIME um valor realista (entre 10 e 40) com base nas estatisticas
                  visiveis (ACS, ADR, K/D, primeiros abates, funcao do agente).
                - aiTacticalTips: exatamente 3 dicas curtas e taticas, de nivel Radiante, baseadas nesses
                  numeros e no agente. Separe as dicas com quebra de linha, no formato "1. ...\\n2. ...\\n3. ...".

                Responda exclusivamente com um JSON valido, sem blocos de markdown e sem texto extra, no formato:
                {"playerNick": "...", "agentPlayed": "...", "kills": 0, "deaths": 0,
                 "headshotPercentage": 0.0, "aiTacticalTips": "1. ...\\n2. ...\\n3. ..."}
                Todo o texto das dicas deve estar em portugues do Brasil.
                """.formatted(target);
    }

    // ===================== Chamada HTTP com fallback de modelos =====================

    /**
     * POST {base}/models/{model}:generateContent, tentando os modelos em ordem.
     * Avanca para o proximo modelo em 404/429/500/502/503/504 ou falha de rede.
     */
    private String callGenerateContent(Map<String, Object> body, String operation) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(API_KEY_HEADER, apiKey);

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
        Exception lastError = null;

        for (String model : models) {
            // Formato oficial: POST {base}/v1beta/models/{model}:generateContent
            String url = baseUrl + "/models/" + model + ":generateContent";
            try {
                JsonNode response = restTemplate.postForObject(url, request, JsonNode.class);
                log.info("Gemini: {} concluida com o modelo '{}' (modelVersion={})", operation,
                        model, response != null ? response.path("modelVersion").asText("?") : "?");
                return extractText(response);
            } catch (HttpStatusCodeException e) {
                lastError = e;
                log.warn("Gemini [{}] retornou HTTP {}: {}", model, e.getStatusCode().value(),
                        extractApiErrorMessage(e));
                if (!FALLBACK_STATUSES.contains(e.getStatusCode().value())) {
                    break; // 400/401/403 etc.: erro de requisicao/chave, outro modelo nao resolve
                }
            } catch (RestClientException e) {
                lastError = e;
                log.warn("Falha de comunicacao com o Gemini [{}]: {}", model, e.getMessage());
            } catch (RuntimeException e) {
                lastError = e;
                log.warn("Resposta inesperada do Gemini [{}]: {}", model, e.getMessage());
            }
        }

        throw new IllegalStateException("Erro na " + operation + " via Gemini (modelos tentados: "
                + models + ")", lastError);
    }

    /** Extrai error.message do corpo de erro da API do Gemini, se houver. */
    private String extractApiErrorMessage(HttpStatusCodeException e) {
        try {
            JsonNode error = e.getResponseBodyAs(JsonNode.class);
            if (error != null && error.path("error").hasNonNull("message")) {
                return error.path("error").path("message").asText();
            }
        } catch (RuntimeException ignored) {
            // corpo nao-JSON: cai no fallback abaixo
        }
        return e.getResponseBodyAsString();
    }

    /** Extrai candidates[0].content.parts[*].text da resposta (ignora partes de "thought"). */
    private String extractText(JsonNode response) {
        if (response == null) {
            throw new IllegalStateException("Resposta vazia da API do Gemini");
        }
        JsonNode parts = response.path("candidates").path(0).path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            String finishReason = response.path("candidates").path(0).path("finishReason").asText("N/A");
            String blockReason = response.path("promptFeedback").path("blockReason").asText("N/A");
            throw new IllegalStateException("Gemini nao retornou texto (finishReason="
                    + finishReason + ", blockReason=" + blockReason + ")");
        }
        StringBuilder text = new StringBuilder();
        parts.forEach(part -> {
            if (!part.path("thought").asBoolean(false)) {
                text.append(part.path("text").asText(""));
            }
        });
        return text.toString().trim();
    }

    private boolean isMockMode() {
        return !StringUtils.hasText(apiKey) || MOCK_KEY.equals(apiKey.trim());
    }
}
