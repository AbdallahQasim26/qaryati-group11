package com.group11.qaryati.village.details;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record PhotoSubmissionInput(
        @NotBlank @Size(max=250) String titleAr,
        @Size(max=250) String titleEn,
        @NotBlank @Size(max=500) String captionAr,
        @Size(max=500) String captionEn,
        @NotBlank @Size(max=180) String photographer,
        @Size(max=180) String institution,
        @Size(max=180) String collection,
        @Size(max=180) String accession,
        @Size(max=1200) String sourceUrl,
        LocalDate takenFrom,
        LocalDate takenTo,
        @NotNull Context context,
        @NotNull License license,
        @NotNull Rights rights,
        @Size(max=500) String rightsEvidence) {

    public enum Context {
        MODERN_LOCALITY, PRE_2023_GAZA, OTTOMAN, BRITISH_MANDATE, PRE_DEPOPULATION,
        HISTORICAL_AERIAL, SURVIVING_SITE, DOCUMENTARY_ONLY, CONFLICT_DOCUMENTATION, UNKNOWN;

        boolean permitsCover(String history, String region) {
            return switch (this) {
                case MODERN_LOCALITY -> !"DEPOPULATED".equals(history) && !"DESTROYED".equals(history);
                case PRE_2023_GAZA -> "GAZA_STRIP".equals(region);
                case SURVIVING_SITE, PRE_DEPOPULATION -> "DEPOPULATED".equals(history) || "DESTROYED".equals(history);
                default -> false;
            };
        }
    }

    public enum Rights { OWN_WORK, LICENSED_SOURCE, PERMISSION }

    public enum License {
        CC_BY_4("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/"),
        CC_BY_SA_4("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"),
        CC_BY_SA_3("CC BY-SA 3.0", "https://creativecommons.org/licenses/by-sa/3.0/"),
        CC_BY_SA_25("CC BY-SA 2.5", "https://creativecommons.org/licenses/by-sa/2.5/"),
        CC0("CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/"),
        PUBLIC_DOMAIN("Public Domain", "https://creativecommons.org/publicdomain/mark/1.0/"),
        PERMISSION("Permission documented", null);

        final String label, url;
        License(String label, String url) { this.label=label; this.url=url; }
    }

    void validate() {
        LocalDate earliest = LocalDate.of(1839, 1, 1);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Hebron"));
        if (takenFrom != null && (takenFrom.isBefore(earliest) || takenFrom.isAfter(today))
                || takenTo != null && (takenFrom == null || takenTo.isBefore(takenFrom) || takenTo.isAfter(today)))
            throw invalid("Invalid capture date or date range");
        if (context == Context.PRE_2023_GAZA && (takenFrom == null
                || !(takenTo == null ? takenFrom : takenTo).isBefore(LocalDate.of(2023, 10, 7))))
            throw invalid("A date before 7 October 2023 is required");
        if (has(sourceUrl)) {
            try {
                var url = URI.create(sourceUrl);
                if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null
                        || url.getPort() != -1 && url.getPort() != 443)
                    throw invalid("Use an HTTPS source URL without credentials");
            } catch (IllegalArgumentException ex) {
                throw invalid("Use a valid HTTPS source URL");
            }
        }
        if (rights == Rights.LICENSED_SOURCE && (!has(sourceUrl) || license == License.PERMISSION)
                || rights == Rights.PERMISSION && (!has(rightsEvidence) || license != License.PERMISSION)
                || rights == Rights.OWN_WORK && (license == License.PERMISSION || license == License.PUBLIC_DOMAIN))
            throw invalid("The selected rights require a matching license and evidence");
    }

    static boolean has(String value) { return value != null && !value.isBlank(); }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
