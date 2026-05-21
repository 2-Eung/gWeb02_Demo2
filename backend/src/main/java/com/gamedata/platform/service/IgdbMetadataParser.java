package com.gamedata.platform.service;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;

@Component
public class IgdbMetadataParser {

    public Integer releaseYear(JsonNode game) {
        long firstReleaseDate = game.path("first_release_date").asLong(0);
        if (firstReleaseDate <= 0) {
            return null;
        }
        return LocalDate.ofInstant(Instant.ofEpochSecond(firstReleaseDate), ZoneOffset.UTC).getYear();
    }

    public List<String> names(JsonNode values) {
        if (!values.isArray()) {
            return List.of();
        }

        List<String> names = new ArrayList<>();
        for (JsonNode value : values) {
            String name = value.path("name").asText("").trim();
            if (!name.isBlank()) {
                names.add(name);
            }
        }
        return names;
    }

    public List<CompanyRole> companyRoles(JsonNode involvedCompanies) {
        if (!involvedCompanies.isArray()) {
            return List.of();
        }

        List<CompanyRole> roles = new ArrayList<>();
        for (JsonNode involvedCompany : involvedCompanies) {
            String displayName = involvedCompany.path("company").path("name").asText("").trim();
            if (displayName.isBlank()) {
                continue;
            }
            roles.add(new CompanyRole(
                    displayName,
                    involvedCompany.path("developer").asBoolean(false),
                    involvedCompany.path("publisher").asBoolean(false)));
        }
        return roles;
    }

    public String normalizeName(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9가-힣]+", "-")
                .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "unknown" : normalized;
    }

    public record CompanyRole(String displayName, boolean developer, boolean publisher) {
    }
}
