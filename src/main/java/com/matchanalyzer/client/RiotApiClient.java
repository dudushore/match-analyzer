package com.matchanalyzer.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.matchanalyzer.dto.RiotMatchResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Cliente para buscar a ultima partida de Valorant de um jogador via HenrikDev API v3
 * (GET https://api.henrikdev.xyz/valorant/v3/matches/{region}/{name}/{tag}).
 * <p>
 * Se 'riot.api.key' estiver configurada (e nao for "mock_key"), envia no header Authorization.
 * Caso contrario, realiza a tentativa publica; se a API retornar 401/403/404/429/5xx ou falhar,
 * aciona automaticamente o gerador dinamico de estatisticas realistas (fallback).
 */
@Slf4j
@Service
public class RiotApiClient {

    private static final String MOCK_KEY = "mock_key";
    private static final String MATCHES_PATH = "/valorant/v3/matches/{region}/{name}/{tag}?size=1";

    /** Agentes reais de todas as funcoes (duelistas, iniciadores, controladores, sentinelas). */
    private static final List<String> FALLBACK_AGENTS = List.of(
            "Jett", "Raze", "Reyna", "Phoenix", "Neon", "Yoru", "Iso",
            "Sova", "Skye", "Breach", "KAY/O", "Fade", "Gekko",
            "Omen", "Viper", "Brimstone", "Astra", "Harbor", "Clove",
            "Killjoy", "Cypher", "Sage", "Chamber", "Deadlock", "Vyse");

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String defaultRegion;
    private final String defaultTag;

    public RiotApiClient(RestTemplateBuilder builder,
                         @Value("${riot.api.key:}") String apiKey,
                         @Value("${riot.api.base-url:https://api.henrikdev.xyz}") String baseUrl,
                         @Value("${riot.api.region:br}") String defaultRegion,
                         @Value("${riot.api.default-tag:BR1}") String defaultTag) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.defaultRegion = StringUtils.hasText(defaultRegion) ? defaultRegion.trim() : "br";
        this.defaultTag = StringUtils.hasText(defaultTag) ? defaultTag.trim() : "BR1";
        this.restTemplate = builder
                .rootUri(baseUrl.replaceAll("/+$", ""))
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(15))
                .build();

        if (!hasRealApiKey()) {
            log.info("riot.api.key ausente ou 'mock_key' - requisicoes sem header de chave (fallback dinamico ativo).");
        } else {
            log.info("RiotApiClient configurado com chave de API para HenrikDev ({}).", baseUrl);
        }
    }

    /**
     * Busca as estatisticas da ultima partida do jogador. Nunca propaga falha de rede/API:
     * em qualquer indisponibilidade ou erro (401/404/429/5xx), retorna dados dinamicos realistas.
     *
     * @param playerNick Riot ID no formato "nome#tag" (sem '#', assume tag padrao BR1)
     * @return estatisticas reais (API externa) ou geradas dinamicamente (fallback)
     */
    public RiotMatchResponseDTO getLastMatchStats(String playerNick) {
        RiotId riotId = parseRiotId(playerNick);

        if (MOCK_KEY.equalsIgnoreCase(apiKey)) {
            return generateFallback(riotId, "modo mock_key configurado em riot.api.key");
        }

        try {
            Optional<RiotMatchResponseDTO> stats = fetchFromApi(riotId);
            if (stats.isPresent()) {
                RiotMatchResponseDTO dto = stats.get();
                log.info("[FONTE: API EXTERNA HenrikDev] {} -> agente={}, K/D={}/{}, HS={}%",
                        riotId, dto.getAgentPlayed(), dto.getKills(), dto.getDeaths(), dto.getHeadshotPercentage());
                return dto;
            }
            return generateFallback(riotId, "partida/jogador nao encontrado na resposta da API");
        } catch (HttpStatusCodeException e) {
            int status = e.getStatusCode().value();
            String reason = switch (status) {
                case 401, 403 -> "autenticacao exigida/recusada pela API (HTTP " + status + ")";
                case 404 -> "jogador ou partida nao encontrada (HTTP 404)";
                case 429 -> "Rate Limit Exceeded na API HenrikDev (HTTP 429)";
                default -> "API HenrikDev retornou HTTP " + status;
            };
            log.warn("Erro HTTP {} ao consultar HenrikDev para {}: {}", status, riotId, e.getResponseBodyAsString());
            return generateFallback(riotId, reason);
        } catch (RestClientException e) {
            log.warn("Falha de rede/timeout ao consultar HenrikDev para {}: {}", riotId, e.getMessage());
            return generateFallback(riotId, "falha de comunicacao com a API (" + e.getMessage() + ")");
        } catch (Exception e) {
            log.warn("Erro inesperado ao processar dados da HenrikDev para {}: {}", riotId, e.getMessage());
            return generateFallback(riotId, "erro inesperado (" + e.getClass().getSimpleName() + ")");
        }
    }

    // ===================== Parsing do Riot ID =====================

    /** Separa "nome#tag". Sem '#' (ou tag vazia), usa a tag padrao. */
    RiotId parseRiotId(String playerNick) {
        String raw = playerNick == null ? "" : playerNick.trim();
        int hash = raw.lastIndexOf('#');

        String name = (hash >= 0 ? raw.substring(0, hash) : raw).trim();
        String tag = hash >= 0 ? raw.substring(hash + 1).trim() : "";

        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("Nick do jogador invalido: informe no formato nome#tag (ex.: dudushore#22790)");
        }
        if (!StringUtils.hasText(tag)) {
            tag = defaultTag;
        }
        return new RiotId(name, tag, defaultRegion);
    }

    // ===================== Chamada real (HenrikDev v3) =====================

    private Optional<RiotMatchResponseDTO> fetchFromApi(RiotId id) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        if (hasRealApiKey()) {
            // HenrikDev aceita a chave diretamente no header Authorization
            headers.set(HttpHeaders.AUTHORIZATION, apiKey);
        }

        log.info("Consultando HenrikDev v3: region={}, name={}, tag={} (autenticado={})",
                id.region(), id.name(), id.tag(), hasRealApiKey());
        // Variaveis de URI sao codificadas pelo RestTemplate (espacos, acentos etc.)
        JsonNode root = restTemplate.exchange(MATCHES_PATH, HttpMethod.GET, new HttpEntity<>(headers),
                JsonNode.class, id.region(), id.name(), id.tag()).getBody();

        if (root == null) {
            return Optional.empty();
        }
        JsonNode lastMatch = root.path("data").path(0);
        if (lastMatch.isMissingNode()) {
            return Optional.empty();
        }

        // v3: players.all_players[] | (tolerante a v4: players[])
        JsonNode players = lastMatch.path("players");
        JsonNode allPlayers = players.isArray() ? players : players.path("all_players");

        for (JsonNode p : allPlayers) {
            if (id.name().equalsIgnoreCase(p.path("name").asText())
                    && id.tag().equalsIgnoreCase(p.path("tag").asText())) {
                return Optional.of(toDto(p));
            }
        }
        return Optional.empty();
    }

    private RiotMatchResponseDTO toDto(JsonNode player) {
        JsonNode stats = player.path("stats");

        // v3: stats.headshots | algumas versoes expoem no nivel do jogador
        int head = firstInt(stats, player, "headshots");
        int body = firstInt(stats, player, "bodyshots");
        int legs = firstInt(stats, player, "legshots");
        int totalShots = head + body + legs;
        double hsPercent = totalShots == 0 ? 0.0 : round1(head * 100.0 / totalShots);

        String agent = player.path("character").asText(null);
        if (!StringUtils.hasText(agent)) {
            agent = player.path("agent").path("name").asText("Desconhecido"); // formato v4
        }

        return RiotMatchResponseDTO.builder()
                .kills(stats.path("kills").asInt())
                .deaths(stats.path("deaths").asInt())
                .headshotPercentage(hsPercent)
                .agentPlayed(agent)
                .build();
    }

    private static int firstInt(JsonNode primary, JsonNode secondary, String field) {
        return primary.hasNonNull(field) ? primary.path(field).asInt() : secondary.path(field).asInt();
    }

    // ===================== Fallback dinamico =====================

    public RiotMatchResponseDTO generateFallback(String playerNick, String reason) {
        RiotId id;
        try {
            id = parseRiotId(playerNick);
        } catch (IllegalArgumentException e) {
            id = new RiotId(StringUtils.hasText(playerNick) ? playerNick.trim() : "Jogador", defaultTag, defaultRegion);
        }
        return generateFallback(id, reason);
    }

    private RiotMatchResponseDTO generateFallback(RiotId id, String reason) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        RiotMatchResponseDTO dto = RiotMatchResponseDTO.builder()
                .agentPlayed(FALLBACK_AGENTS.get(rnd.nextInt(FALLBACK_AGENTS.size())))
                .kills(rnd.nextInt(8, 29))      // 8..28
                .deaths(rnd.nextInt(10, 23))    // 10..22
                .headshotPercentage(round1(rnd.nextDouble(12.0, 38.0)))
                .build();

        log.warn("[FONTE: GERADOR DINAMICO (fallback)] motivo: {}", reason);
        log.info("[FONTE: GERADOR DINAMICO (fallback)] {} -> agente={}, K/D={}/{}, HS={}%",
                id, dto.getAgentPlayed(), dto.getKills(), dto.getDeaths(), dto.getHeadshotPercentage());
        return dto;
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private boolean hasRealApiKey() {
        return StringUtils.hasText(apiKey) && !MOCK_KEY.equalsIgnoreCase(apiKey);
    }

    /** Riot ID ja separado. */
    record RiotId(String name, String tag, String region) {
        @Override
        public String toString() {
            return name + "#" + tag + " (" + region.toLowerCase(Locale.ROOT) + ")";
        }
    }
}
