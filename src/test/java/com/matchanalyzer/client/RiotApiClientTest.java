package com.matchanalyzer.client;

import com.matchanalyzer.dto.RiotMatchResponseDTO;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class RiotApiClientTest {

    private static final String BASE_URL = "https://api.henrikdev.xyz";

    @Test
    void parseRiotIdExtractsNameAndTagOrUsesDefault() {
        RiotApiClient client = new RiotApiClient(new RestTemplateBuilder(), "mock_key", BASE_URL, "br", "BR1");

        RiotApiClient.RiotId withTag = client.parseRiotId("dudushore#22790");
        assertEquals("dudushore", withTag.name());
        assertEquals("22790", withTag.tag());
        assertEquals("br", withTag.region());

        RiotApiClient.RiotId withoutTag = client.parseRiotId("dudushore");
        assertEquals("dudushore", withoutTag.name());
        assertEquals("BR1", withoutTag.tag());

        RiotApiClient.RiotId emptyTag = client.parseRiotId("dudushore#");
        assertEquals("BR1", emptyTag.tag());

        assertThrows(IllegalArgumentException.class, () -> client.parseRiotId("#BR1"));
        assertThrows(IllegalArgumentException.class, () -> client.parseRiotId("   "));
    }

    @Test
    void mockModeGeneratesRealisticDynamicStatsWithinExpectedBounds() {
        RiotApiClient client = new RiotApiClient(new RestTemplateBuilder(), "mock_key", BASE_URL, "br", "BR1");

        for (int i = 0; i < 20; i++) {
            RiotMatchResponseDTO dto = client.getLastMatchStats("dudushore#22790");
            assertNotNull(dto.getAgentPlayed());
            assertFalse(dto.getAgentPlayed().isBlank());
            assertTrue(dto.getKills() >= 8 && dto.getKills() <= 28);
            assertTrue(dto.getDeaths() >= 10 && dto.getDeaths() <= 22);
            assertTrue(dto.getHeadshotPercentage() >= 12.0 && dto.getHeadshotPercentage() <= 38.0);
        }
    }

    @Test
    void fetchesAndParsesHenrikDevV3MatchResponse() {
        AtomicReference<MockRestServiceServer> serverRef = new AtomicReference<>();
        RestTemplateBuilder builder = new RestTemplateBuilder()
                .customizers(rt -> serverRef.set(MockRestServiceServer.bindTo(rt).build()));

        RiotApiClient client = new RiotApiClient(builder, "HDEV-test-key", BASE_URL, "br", "BR1");

        String payload = """
                {
                  "status": 200,
                  "data": [
                    {
                      "players": {
                        "all_players": [
                          {
                            "name": "dudushore",
                            "tag": "22790",
                            "character": "Omen",
                            "stats": {
                              "kills": 21,
                              "deaths": 13,
                              "headshots": 15,
                              "bodyshots": 30,
                              "legshots": 5
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        serverRef.get().expect(requestTo(BASE_URL + "/valorant/v3/matches/br/dudushore/22790?size=1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "HDEV-test-key"))
                .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));

        RiotMatchResponseDTO dto = client.getLastMatchStats("dudushore#22790");

        serverRef.get().verify();
        assertEquals("Omen", dto.getAgentPlayed());
        assertEquals(21, dto.getKills());
        assertEquals(13, dto.getDeaths());
        assertEquals(30.0, dto.getHeadshotPercentage()); // 15 / (15 + 30 + 5) * 100
    }

    @Test
    void fallsBackGracefullyOnRateLimitOrNotFound() {
        AtomicReference<MockRestServiceServer> serverRef = new AtomicReference<>();
        RestTemplateBuilder builder = new RestTemplateBuilder()
                .customizers(rt -> serverRef.set(MockRestServiceServer.bindTo(rt).build()));

        RiotApiClient client = new RiotApiClient(builder, "HDEV-test-key", BASE_URL, "br", "BR1");

        serverRef.get().expect(requestTo(BASE_URL + "/valorant/v3/matches/br/dudushore/22790?size=1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        RiotMatchResponseDTO dto = client.getLastMatchStats("dudushore#22790");

        serverRef.get().verify();
        assertNotNull(dto.getAgentPlayed());
        assertTrue(dto.getKills() >= 8 && dto.getKills() <= 28);
    }
}
