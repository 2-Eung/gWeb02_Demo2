package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

class SteamAppDetailsParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SteamAppDetailsParser parser = new SteamAppDetailsParser();

    @Test
    void parsesReleaseYearFromSteamDateText() throws Exception {
        JsonNode data = objectMapper.readTree("""
                {
                  "release_date": {"coming_soon": false, "date": "Nov 20, 2023"}
                }
                """);

        assertThat(parser.releaseYear(data)).isEqualTo(2023);
    }

    @Test
    void cleansHtmlDescriptionsWithoutLosingReadableText() {
        String cleaned = parser.cleanText("""
                <p>Dota&nbsp;2</p><br><ul><li>Free &amp; competitive</li></ul>
                """);

        assertThat(cleaned).contains("Dota 2");
        assertThat(cleaned).contains("Free & competitive");
        assertThat(cleaned).doesNotContain("<p>", "<li>");
    }

    @Test
    void parsesSteamSupportedLanguagesFromHtmlAndFootnotes() {
        assertThat(parser.parseSupportedLanguages("""
                English<strong>*</strong>, Korean<br>Japanese<br><br>*languages with full audio support
                """))
                .containsExactly("English", "Korean", "Japanese");
    }

    @Test
    void parsesPaidAndFreePriceSnapshots() throws Exception {
        JsonNode paid = objectMapper.readTree("""
                {
                  "is_free": false,
                  "price_overview": {
                    "currency": "KRW",
                    "initial": 32000,
                    "final": 16000,
                    "discount_percent": 50
                  }
                }
                """);
        JsonNode free = objectMapper.readTree("""
                {
                  "is_free": true
                }
                """);

        SteamAppDetailsParser.PriceSnapshot paidPrice = parser.priceSnapshot(paid, "KRW").orElseThrow();
        SteamAppDetailsParser.PriceSnapshot freePrice = parser.priceSnapshot(free, "KRW").orElseThrow();

        assertThat(paidPrice.currency()).isEqualTo("KRW");
        assertThat(paidPrice.initialPriceMinor()).isEqualTo(32000);
        assertThat(paidPrice.finalPriceMinor()).isEqualTo(16000);
        assertThat(paidPrice.discountPercent()).isEqualTo(50);
        assertThat(freePrice.finalPriceMinor()).isZero();
    }
}
