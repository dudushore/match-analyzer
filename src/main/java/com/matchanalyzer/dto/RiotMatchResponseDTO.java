package com.matchanalyzer.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Estatisticas resumidas da ultima partida de Valorant de um jogador,
 * conforme retornadas (ou simuladas) pela API da Riot Games.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RiotMatchResponseDTO {

    private int kills;
    private int deaths;
    private double headshotPercentage;
    private String agentPlayed;
}

