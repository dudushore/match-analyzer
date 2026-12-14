package com.matchanalyzer.controller;

import com.matchanalyzer.config.RateLimitFilter;
import com.matchanalyzer.model.MatchAnalysis;
import com.matchanalyzer.service.MatchAnalysisService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(MatchAnalysisController.class)
@Import({GlobalExceptionHandler.class, RateLimitFilter.class})
@TestPropertySource(properties = "app.rate-limit.max-requests-per-minute=3")
class MatchAnalysisControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MatchAnalysisService service;

    @Test
    void postByNickDecodesEncodedHashAndReturns200() throws Exception {
        MatchAnalysis response = MatchAnalysis.builder()
                .id(UUID.randomUUID())
                .playerNick("dudushore#22790")
                .agentPlayed("Omen")
                .kills(18)
                .deaths(12)
                .headshotPercentage(28.5)
                .aiTacticalTips("1. Dica")
                .build();
        when(service.analyzePlayer("dudushore#22790")).thenReturn(response);

        mockMvc.perform(post(URI.create("/api/analysis/dudushore%2322790"))
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.1");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.playerNick").value("dudushore#22790"))
                .andExpect(jsonPath("$.agentPlayed").value("Omen"));

        verify(service).analyzePlayer("dudushore#22790");
    }

    @Test
    void postScreenshotReturns200AndRejectsMissingImageWith400() throws Exception {
        MatchAnalysis response = MatchAnalysis.builder()
                .id(UUID.randomUUID())
                .playerNick("dudushore#22790")
                .agentPlayed("Jett")
                .kills(24)
                .deaths(11)
                .headshotPercentage(32.0)
                .aiTacticalTips("1. Dica")
                .build();
        when(service.analyzeScreenshot(any(), eq("dudushore#22790"))).thenReturn(response);

        MockMultipartFile img = new MockMultipartFile("image", "print.png", "image/png", new byte[]{1, 2});
        mockMvc.perform(multipart("/api/analysis/screenshot")
                        .file(img)
                        .param("playerNick", "dudushore#22790")
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.2");
                            return req;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agentPlayed").value("Jett"));

        mockMvc.perform(multipart("/api/analysis/screenshot")
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.2");
                            return req;
                        }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void getRecentReturnsListWithoutConsumingPostRateLimit() throws Exception {
        when(service.getRecentAnalyses()).thenReturn(List.of(
                MatchAnalysis.builder().playerNick("dudushore#22790").agentPlayed("Sova").build()));

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/analysis")
                            .with(req -> {
                                req.setRemoteAddr("10.0.0.3");
                                return req;
                            }))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].playerNick").value("dudushore#22790"));
        }
    }

    @Test
    void rateLimitBlocksExcessivePostRequestsFromSameIpWith429() throws Exception {
        when(service.analyzePlayer(any())).thenReturn(MatchAnalysis.builder().playerNick("Test#BR1").build());

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post(URI.create("/api/analysis/Test%23BR1"))
                            .with(req -> {
                                req.setRemoteAddr("10.0.0.99");
                                return req;
                            }))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post(URI.create("/api/analysis/Test%23BR1"))
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.99");
                            return req;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.detail").exists());
    }
}
