package com.group11.qaryati.locality;

import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/** Publication rules shared by the offline import and the portable catalog. */
public record ReviewedPhoto(String assetKey, String title, String author, String originalUrl, String licenseUrl,
        String license, String altText, String caption, String takenWhen, String photoKind, int displayOrder,
        String source) {

    private static final Map<String, String> LICENSE_PATH = Map.of(
            "CC BY 2.0", "/licenses/by/2.0/", "CC BY 3.0", "/licenses/by/3.0/",
            "CC BY 4.0", "/licenses/by/4.0/", "CC BY-SA 2.0", "/licenses/by-sa/2.0/",
            "CC BY-SA 2.5", "/licenses/by-sa/2.5/",
            "CC BY-SA 3.0", "/licenses/by-sa/3.0/",
            "CC BY-SA 4.0", "/licenses/by-sa/4.0/", "CC0 1.0", "/publicdomain/zero/1.0/");
    private static final Set<String> KINDS = Set.of("DOCUMENTARY", "ARCHIVAL", "HERITAGE", "LANDSCAPE");

    public boolean valid(String sourceUrl, LocalDate today) {
        return assetKey != null && assetKey.matches("[0-9a-f]{64}")
                && text(title, 250) && text(author, 180) && text(altText, 250) && text(caption, 500)
                && originalUrl != null && originalUrl.length() <= 2000 && validRights(sourceUrl)
                && photoKind != null && KINDS.contains(photoKind)
                && displayOrder >= 0 && displayOrder <= 49 && validPhotoDate(today, ReviewedArchive.item(sourceUrl) != null);
    }

    private boolean validRights(String sourceUrl) {
        var archive = ReviewedArchive.item(sourceUrl);
        if (archive != null) {
            return "ARCHIVAL".equals(photoKind) && archive.originalUrl().equals(originalUrl)
                    && archive.rights().equals(license) && archive.rightsUrl().equals(licenseUrl);
        }
        return matchingUrl(sourceUrl, "commons.wikimedia.org", "/wiki/File:")
                && matchingUrl(originalUrl, "upload.wikimedia.org", "/wikipedia/commons/")
                && license != null && LICENSE_PATH.containsKey(license)
                && ("https://creativecommons.org" + LICENSE_PATH.get(license)).equals(licenseUrl);
    }

    private boolean validPhotoDate(LocalDate today, boolean archive) {
        if (takenWhen == null) return true;
        if (takenWhen.matches("[0-9]{4}")) return validYear(takenWhen, today);
        if (archive && takenWhen.matches("c\\. [0-9]{4}")) return validYear(takenWhen.substring(3), today);
        if (archive && takenWhen.matches("[0-9]{4}–[0-9]{4}")) {
            String from = takenWhen.substring(0, 4), to = takenWhen.substring(5);
            return from.compareTo(to) <= 0 && validYear(from, today) && validYear(to, today);
        }
        try {
            if (archive && takenWhen.matches("[0-9]{4}-[0-9]{2}"))
                return validYear(takenWhen.substring(0, 4), today)
                        && !java.time.YearMonth.parse(takenWhen).isAfter(java.time.YearMonth.from(today));
            LocalDate taken = LocalDate.parse(takenWhen);
            return taken.getYear() >= 1839 && !taken.isAfter(today);
        } catch (DateTimeException ex) {
            return false;
        }
    }

    private static boolean validYear(String value, LocalDate today) {
        int year = Integer.parseInt(value);
        return year >= 1839 && year <= today.getYear();
    }

    private static boolean matchingUrl(String value, String host, String prefix) {
        if (value == null) return false;
        try {
            URI uri = URI.create(value);
            return "https".equals(uri.getScheme()) && host.equals(uri.getHost()) && uri.getPort() == -1
                    && uri.getUserInfo() == null && uri.getRawFragment() == null && uri.getRawQuery() == null
                    && uri.getPath().startsWith(prefix) && uri.getPath().length() > prefix.length()
                    && !uri.getPath().contains("..");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit
                && value.codePoints().noneMatch(Character::isISOControl);
    }
}
