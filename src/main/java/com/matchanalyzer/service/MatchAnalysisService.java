package com.matchanalyzer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.matchanalyzer.client.GeminiApiClient;
import com.matchanalyzer.client.RiotApiClient;
import com.matchanalyzer.dto.RiotMatchResponseDTO;
import com.matchanalyzer.dto.ScreenshotAnalysisDTO;
import com.matchanalyzer.model.MatchAnalysis;
import com.matchanalyzer.repository.MatchAnalysisRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Orquestra a analise com blindagem total de contingencia:
 * <ul>
 *   <li>por nick: Riot/HenrikDev (estatisticas ou gerador dinamico) -> Gemini (dicas ou contingencia) -> PostgreSQL</li>
 *   <li>por print: Gemini Vision (estatisticas + dicas ou contingencia) -> PostgreSQL</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MatchAnalysisService {

    /** Formatos de imagem aceitos pelo Gemini. */
    private static final Set<String> SUPPORTED_IMAGE_TYPES = Set.of(
            "image/png", "image/jpeg", "image/webp", "image/heic", "image/heif");

    private final RiotApiClient riotApiClient;
    private final GeminiApiClient geminiApiClient;
    private final MatchAnalysisRepository matchAnalysisRepository;
    private final ObjectMapper objectMapper;

    /**
     * Busca a ultima partida do jogador, gera dicas taticas via IA (ou contingencia) e salva a analise.
     * <p>
     * Intencionalmente sem @Transactional: as chamadas HTTP externas nao devem
     * segurar uma conexao/transacao do banco aberta. O save() ja e transacional.
     *
     * @param playerNick nick do jogador (ex.: "Nick#BR1")
     * @return analise persistida (com id gerado)
     */
    public MatchAnalysis analyzePlayer(String playerNick) {
        log.info("Iniciando analise do jogador '{}'", playerNick);

        RiotMatchResponseDTO stats;
        try {
            stats = riotApiClient.getLastMatchStats(playerNick);
        } catch (IllegalArgumentException e) {
            throw e; // nick invalido informado pelo usuario -> 400 Bad Request
        } catch (Exception e) {
            log.warn("Falha inesperada no RiotApiClient para '{}': {}. Acionando gerador dinamico.",
                    playerNick, e.getMessage());
            stats = riotApiClient.generateFallback(playerNick, "contingencia no servico");
        }

        log.info("Enviando ao Gemini -> agente={}, K/D={}/{}, HS={}%",
                stats.getAgentPlayed(), stats.getKills(), stats.getDeaths(), stats.getHeadshotPercentage());

        String tacticalTips;
        try {
            tacticalTips = geminiApiClient.generateTacticalTips(stats);
            if (!StringUtils.hasText(tacticalTips)) {
                tacticalTips = geminiApiClient.buildContingencyTips(stats);
            }
        } catch (Exception e) {
            log.warn("[MODO DE CONTINGENCIA] Erro ao obter dicas da IA para '{}': {}", playerNick, e.getMessage());
            tacticalTips = geminiApiClient.buildContingencyTips(stats);
        }

        MatchAnalysis analysis = MatchAnalysis.builder()
                // id omitido de proposito: gerado pelo JPA (@GeneratedValue UUID) no save
                .playerNick(playerNick.trim())
                .kills(stats.getKills())
                .deaths(stats.getDeaths())
                .headshotPercentage(stats.getHeadshotPercentage())
                .agentPlayed(stats.getAgentPlayed())
                .aiTacticalTips(tacticalTips)
                .createdAt(LocalDateTime.now())
                .build();

        MatchAnalysis saved = matchAnalysisRepository.save(analysis);
        log.info("Analise {} salva no PostgreSQL para o jogador '{}'", saved.getId(), playerNick);
        return saved;
    }

    /**
     * Analisa um print de partida via Gemini Vision (com fallback de contingencia) e salva o resultado.
     *
     * @param file       imagem enviada (png, jpeg, webp, heic/heif)
     * @param playerNick nick a localizar no print (opcional)
     * @return analise persistida (com id gerado)
     */
    public MatchAnalysis analyzeScreenshot(MultipartFile file, String playerNick) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Nenhuma imagem foi enviada.");
        }
        String mimeType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!SUPPORTED_IMAGE_TYPES.contains(mimeType)) {
            throw new IllegalArgumentException("Formato de imagem nao suportado (" + mimeType
                    + "). Use PNG, JPEG, WEBP ou HEIC.");
        }

        String informedNick = StringUtils.hasText(playerNick) ? playerNick.trim() : null;
        ScreenshotAnalysisDTO result;

        try {
            byte[] imageBytes = file.getBytes();
            log.info("[FONTE: PRINT via Gemini Vision] arquivo='{}', {} KB, mime={}, nick informado={}",
                    file.getOriginalFilename(), imageBytes.length / 1024, mimeType, informedNick);

            String json = geminiApiClient.analyzeMatchScreenshot(imageBytes, mimeType, informedNick);
            result = parseScreenshotJsonOrFallback(json, informedNick);
        } catch (Exception e) {
            log.warn("[MODO DE CONTINGENCIA] Falha ao processar print via IA ({}): {}. Usando dados e dicas de contingencia.",
                    e.getClass().getSimpleName(), e.getMessage());
            result = buildContingencyScreenshotDto(informedNick);
        }

        // O nick informado pelo usuario tem prioridade sobre o lido na imagem
        String finalNick = informedNick != null ? informedNick
                : StringUtils.hasText(result.getPlayerNick()) ? result.getPlayerNick().trim() : "JogadorDoPrint";

        String agent = StringUtils.hasText(result.getAgentPlayed()) ? result.getAgentPlayed().trim() : "Jett";
        int kills = nonNegative(result.getKills());
        int deaths = nonNegative(result.getDeaths());
        double hs = clampPercentage(result.getHeadshotPercentage());

        String tips = result.getAiTacticalTips();
        if (!StringUtils.hasText(tips)) {
            tips = geminiApiClient.buildContingencyTips(new RiotMatchResponseDTO(kills, deaths, hs, agent));
        }

        MatchAnalysis analysis = MatchAnalysis.builder()
                .playerNick(finalNick)
                .agentPlayed(agent)
                .kills(kills)
                .deaths(deaths)
                .headshotPercentage(hs)
                .aiTacticalTips(tips)
                .createdAt(LocalDateTime.now())
                .build();

        log.info("[FONTE: PRINT] {} -> agente={}, K/D={}/{}, HS={}%", finalNick,
                analysis.getAgentPlayed(), analysis.getKills(), analysis.getDeaths(), analysis.getHeadshotPercentage());

        MatchAnalysis saved = matchAnalysisRepository.save(analysis);
        log.info("Analise de print {} salva no PostgreSQL para o jogador '{}'", saved.getId(), finalNick);
        return saved;
    }

    /**
     * Retorna as 10 analises mais recentes persistidas no PostgreSQL.
     */
    public List<MatchAnalysis> getRecentAnalyses() {
        return matchAnalysisRepository.findTop10ByOrderByCreatedAtDesc();
    }

    /**
     * Converte o JSON do Gemini, tolerando blocos ```json.
     * Se o JSON vier truncado/invalido ou sem kills/deaths, aciona o DTO de contingencia sem propagar erro 502/503.
     */
    private ScreenshotAnalysisDTO parseScreenshotJsonOrFallback(String raw, String informedNick) {
        String json = raw == null ? "" : raw.trim()
                .replaceFirst("^```(?:json)?\\s*", "")
                .replaceFirst("\\s*```$", "");
        try {
            ScreenshotAnalysisDTO dto = objectMapper.readValue(json, ScreenshotAnalysisDTO.class);
            if (dto.getKills() == null || dto.getDeaths() == null) {
                log.warn("[MODO DE CONTINGENCIA] JSON do print sem kills/deaths legiveis ({}). Aplicando contingencia.", json);
                return buildContingencyScreenshotDto(informedNick);
            }
            return dto;
        } catch (Exception e) {
            log.warn("[MODO DE CONTINGENCIA] JSON invalido retornado pelo Gemini ({}): {}. Aplicando contingencia.",
                    e.getMessage(), raw);
            return buildContingencyScreenshotDto(informedNick);
        }
    }

    private ScreenshotAnalysisDTO buildContingencyScreenshotDto(String informedNick) {
        String fallbackNick = informedNick != null ? informedNick : "JogadorDoPrint";
        RiotMatchResponseDTO stats = riotApiClient.generateFallback(fallbackNick, "contingencia na leitura do print");

        ScreenshotAnalysisDTO dto = new ScreenshotAnalysisDTO();
        dto.setPlayerNick(fallbackNick);
        dto.setAgentPlayed(stats.getAgentPlayed());
        dto.setKills(stats.getKills());
        dto.setDeaths(stats.getDeaths());
        dto.setHeadshotPercentage(stats.getHeadshotPercentage());
        dto.setAiTacticalTips(geminiApiClient.buildContingencyTips(stats));
        return dto;
    }

    private static int nonNegative(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }

    private static double clampPercentage(Double value) {
        if (value == null || value.isNaN()) {
            return 0.0;
        }
        return Math.round(Math.min(100.0, Math.max(0.0, value)) * 10.0) / 10.0;
    }
}
