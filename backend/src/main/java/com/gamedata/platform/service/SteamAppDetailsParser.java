package com.gamedata.platform.service;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class SteamAppDetailsParser {

    private static final Pattern YEAR_PATTERN = Pattern.compile("(19|20)\\d{2}");
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");

    public Integer releaseYear(JsonNode data) {
        String releaseDate = data.path("release_date").path("date").asText("");
        Matcher matcher = YEAR_PATTERN.matcher(releaseDate);
        if (!matcher.find()) {
            return null;
        }
        return Integer.parseInt(matcher.group());
    }

    public Optional<PriceSnapshot> priceSnapshot(JsonNode data, String configuredCurrency) {
        JsonNode price = data.path("price_overview");
        boolean isFree = data.path("is_free").asBoolean(false);
        if (!price.isObject() && !isFree) {
            return Optional.empty();
        }

        return Optional.of(new PriceSnapshot(
                price.path("currency").asText(configuredCurrency),
                isFree ? 0 : price.path("initial").asInt(0),
                isFree ? 0 : price.path("final").asInt(0),
                isFree ? 0 : price.path("discount_percent").asInt(0)));
    }

    public List<String> parseSupportedLanguages(String rawLanguages) {
        if (rawLanguages == null || rawLanguages.isBlank()) {
            return List.of();
        }

        String cleaned = cleanText(rawLanguages)
                .replace("*", "")
                .replace("languages with full audio support", "")
                .replace("언어는 전체 오디오를 지원합니다", "");

        LinkedHashSet<String> languages = new LinkedHashSet<>();
        for (String part : cleaned.split("[,;\\n]+")) {
            String language = part.trim();
            if (!language.isBlank() && language.length() <= 80) {
                languages.add(language);
            }
        }
        return List.copyOf(languages);
    }

    public String cleanText(String value) {
        if (value == null) {
            return "";
        }

        String withLineBreaks = value
                .replace("<br>", "\n")
                .replace("<br/>", "\n")
                .replace("<br />", "\n");
        String withoutTags = TAG_PATTERN.matcher(withLineBreaks).replaceAll(" ");
        return HtmlUtils.htmlUnescape(withoutTags)
                .replace('\u00A0', ' ')
                .replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    public String normalizeName(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9가-힣]+", "-")
                .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "unknown" : normalized;
    }

    public String slugify(String title, long appid) {
        String slug = normalizeName(title);
        if (slug.equals("unknown")) {
            return "steam-app-" + appid;
        }
        return slug;
    }

    public record PriceSnapshot(
            String currency,
            int initialPriceMinor,
            int finalPriceMinor,
            int discountPercent) {
    }
}
