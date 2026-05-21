package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

class IgdbMetadataParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final IgdbMetadataParser parser = new IgdbMetadataParser();

    @Test
    void parsesReleaseYearNamesAndCompanyRolesFromSampleGame() throws Exception {
        JsonNode game = objectMapper.readTree("""
                {
                  "name": "Dota 2",
                  "first_release_date": 1372723200,
                  "genres": [
                    {"name": "MOBA"},
                    {"name": "Strategy"}
                  ],
                  "involved_companies": [
                    {
                      "developer": true,
                      "publisher": true,
                      "company": {"name": "Valve"}
                    }
                  ]
                }
                """);

        assertThat(parser.releaseYear(game)).isEqualTo(2013);
        assertThat(parser.names(game.path("genres"))).containsExactly("MOBA", "Strategy");
        assertThat(parser.companyRoles(game.path("involved_companies")))
                .containsExactly(new IgdbMetadataParser.CompanyRole("Valve", true, true));
    }

    @Test
    void normalizesNamesForDictionaryKeys() {
        assertThat(parser.normalizeName("Valve Software!")).isEqualTo("valve-software");
        assertThat(parser.normalizeName("")).isEqualTo("unknown");
    }
}
