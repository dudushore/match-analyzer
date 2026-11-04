package com.matchanalyzer.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * JSON retornado pelo Gemini Vision ao analisar um print de partida.
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScreenshotAnalysisDTO {

    private String playerNick;
    private String agentPlayed;
    private Integer kills;
    private Integer deaths;
    private Double headshotPercentage;
    private String aiTacticalTips;
}

