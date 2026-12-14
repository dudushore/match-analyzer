package com.matchanalyzer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.matchanalyzer.client.GeminiApiClient;
import com.matchanalyzer.client.RiotApiClient;
import com.matchanalyzer.dto.RiotMatchResponseDTO;
import com.matchanalyzer.model.MatchAnalysis;
import com.matchanalyzer.repository.MatchAnalysisRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.client.HttpServerErrorException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MatchAnalysisServiceTest {

    private RiotApiClient riotApiClient;
    private GeminiApiClient geminiApiClient;
    private MatchAnalysisRepository repository;
    private MatchAnalysisService service;

    @BeforeEach
    void setUp() {
        riotApiClient = mock(RiotApiClient.class);
        geminiApiClient = mock(GeminiApiClient.class);
        repository = mock(MatchAnalysisRepository.class);
        when(repository.save(any(MatchAnalysis.class))).thenAnswer(inv -> {
            MatchAnalysis entity = inv.getArgument(0);
            entity.setId(UUID.randomUUID());
            return entity;
        });
        service = new MatchAnalysisService(riotApiClient, geminiApiClient, repository, new ObjectMapper());
    }

    @Test
    void analyzePlayerPersistsWithContingencyTipsWhenGeminiThrows503() {
        RiotMatchResponseDTO stats = new RiotMatchResponseDTO(22, 14, 27.5, "Jett");
        when(riotApiClient.getLastMatchStats("dudushore#22790")).thenReturn(stats);
        when(geminiApiClient.generateTacticalTips(stats)).thenThrow(
                HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "503",
                        HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8));
        when(geminiApiClient.buildContingencyTips(stats)).thenCallRealMethod();

        MatchAnalysis saved = service.analyzePlayer("dudushore#22790");

        assertNotNull(saved.getId());
        assertEquals("dudushore#22790", saved.getPlayerNick());
        assertEquals("Jett", saved.getAgentPlayed());
        assertTrue(saved.getAiTacticalTips().startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
        verify(repository, times(1)).save(any(MatchAnalysis.class));
    }

    @Test
    void analyzeScreenshotParsesJsonAndPrioritizesInformedNick() {
        String aiJson = """
                {
                  "playerNick": "OutroNick",
                  "agentPlayed": "Viper",
                  "kills": 19,
                  "deaths": 11,
                  "headshotPercentage": 29.4,
                  "aiTacticalTips": "1. Dica A\\n2. Dica B\\n3. Dica C"
                }
                """;
        when(geminiApiClient.analyzeMatchScreenshot(any(), eq("image/png"), eq("dudushore#22790")))
                .thenReturn(aiJson);

        MockMultipartFile file = new MockMultipartFile("image", "placar.png", "image/png", new byte[]{1, 2, 3});
        MatchAnalysis saved = service.analyzeScreenshot(file, "dudushore#22790");

        assertNotNull(saved.getId());
        assertEquals("dudushore#22790", saved.getPlayerNick());
        assertEquals("Viper", saved.getAgentPlayed());
        assertEquals(19, saved.getKills());
        assertEquals(11, saved.getDeaths());
        assertEquals(29.4, saved.getHeadshotPercentage());
        verify(repository, times(1)).save(any(MatchAnalysis.class));
    }

    @Test
    void analyzeScreenshotFallsBackGracefullyOnMalformedJson() {
        when(geminiApiClient.analyzeMatchScreenshot(any(), eq("image/png"), isNull()))
                .thenReturn("NOT_VALID_JSON");
        RiotMatchResponseDTO fallbackStats = new RiotMatchResponseDTO(14, 15, 21.0, "Raze");
        when(riotApiClient.generateFallback(anyString(), anyString())).thenReturn(fallbackStats);
        when(geminiApiClient.buildContingencyTips(fallbackStats)).thenCallRealMethod();

        MockMultipartFile file = new MockMultipartFile("image", "placar.png", "image/png", new byte[]{1, 2, 3});
        MatchAnalysis saved = service.analyzeScreenshot(file, null);

        assertNotNull(saved.getId());
        assertEquals("Raze", saved.getAgentPlayed());
        assertTrue(saved.getAiTacticalTips().startsWith(GeminiApiClient.CONTINGENCY_PREFIX));
        verify(repository, times(1)).save(any(MatchAnalysis.class));
    }

    @Test
    void analyzeScreenshotRejectsUnsupportedFormatOrEmptyFile() {
        MockMultipartFile gif = new MockMultipartFile("image", "anim.gif", "image/gif", new byte[]{1});
        MockMultipartFile empty = new MockMultipartFile("image", "empty.png", "image/png", new byte[0]);

        assertThrows(IllegalArgumentException.class, () -> service.analyzeScreenshot(gif, null));
        assertThrows(IllegalArgumentException.class, () -> service.analyzeScreenshot(empty, null));
        verify(repository, never()).save(any());
    }

    @Test
    void getRecentAnalysesDelegatesToRepository() {
        List<MatchAnalysis> expected = List.of(MatchAnalysis.builder().playerNick("dudushore#22790").build());
        when(repository.findTop10ByOrderByCreatedAtDesc()).thenReturn(expected);

        assertEquals(expected, service.getRecentAnalyses());
    }
}
