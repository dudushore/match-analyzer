package com.matchanalyzer.controller;

import com.matchanalyzer.model.MatchAnalysis;
import com.matchanalyzer.service.MatchAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/analysis")
@RequiredArgsConstructor
public class MatchAnalysisController {

    private final MatchAnalysisService matchAnalysisService;

    /**
     * Lista as 10 analises mais recentes salvas no PostgreSQL.
     */
    @GetMapping
    public ResponseEntity<List<MatchAnalysis>> getRecent() {
        return ResponseEntity.ok(matchAnalysisService.getRecentAnalyses());
    }

    /**
     * Analisa um print de partida (Tracker.gg ou placar/carreira do Valorant) via Gemini Vision.
     * Retorna HTTP 200 OK mesmo em modo de contingencia (sem propagar 502/503).
     */
    @PostMapping(value = "/screenshot", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MatchAnalysis> analyzeScreenshot(
            @RequestParam("image") MultipartFile image,
            @RequestParam(value = "playerNick", required = false) String playerNick) {
        MatchAnalysis saved = matchAnalysisService.analyzeScreenshot(image, playerNick);
        return ResponseEntity.ok(saved);
    }

    /**
     * Dispara a analise da ultima partida do jogador.
     * Retorna HTTP 200 OK mesmo em modo de contingencia (sem propagar 502/503).
     * <p>
     * Obs.: Riot IDs contem '#', que precisa ser enviado codificado na URL como %23
     * (ex.: POST /api/analysis/dudushore%2322790). O Spring decodifica o @PathVariable
     * automaticamente, entao o service recebe "dudushore#22790".
     */
    @PostMapping("/{playerNick}")
    public ResponseEntity<MatchAnalysis> analyze(@PathVariable String playerNick) {
        MatchAnalysis saved = matchAnalysisService.analyzePlayer(playerNick);
        return ResponseEntity.ok(saved);
    }
}
