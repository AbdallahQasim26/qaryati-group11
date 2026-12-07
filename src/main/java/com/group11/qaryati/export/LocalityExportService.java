package com.group11.qaryati.export;

import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import com.group11.qaryati.export.LocalityExportDtos.History;
import com.group11.qaryati.export.LocalityExportDtos.Locality;
import com.group11.qaryati.export.LocalityExportDtos.Name;
import com.group11.qaryati.export.LocalityExportDtos.Population;
import com.group11.qaryati.export.LocalityExportDtos.Source;
import com.group11.qaryati.village.NameSearch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LocalityExportService {
    public static final int DEFAULT_LIMIT = 1000;
    public static final int MAX_LIMIT = 1000;
    public static final int MAX_RELATED_RECORDS = 20_000;
    private static final List<String> ALL_CATEGORIES = List.of("localities", "names", "population", "history", "sources");

    private final LocalityExportRepository repository;

    public LocalityExportService(LocalityExportRepository repository) {
        this.repository = repository;
    }

    /** Returns a page of localities filtered by name and governorate with the requested related categories. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ExportPage export(String name, String governorate, String requestedCategories, int limit, int offset) {
        if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
            throw new ValidationException("Invalid export pagination (limit 1-" + MAX_LIMIT + ", offset >= 0)");
        }
        String cleanName = NameSearch.cleanDiscoveryFilter(name, 150, "name");
        String cleanGovernorate = NameSearch.cleanDiscoveryFilter(governorate, 100, "governorate");
        List<String> categories = parseCategories(requestedCategories);
        String pattern = cleanName.isEmpty() ? null : NameSearch.pattern(cleanName, "CONTAINS");

        var budget = new ExportSizeBudget();
        List<LocalityExportRepository.LocalityRow> page = repository.findLocalities(
                cleanGovernorate.isEmpty() ? null : cleanGovernorate, pattern, limit + 1, offset, budget);
        boolean hasMore = page.size() > limit;
        List<LocalityExportRepository.LocalityRow> localities = hasMore
                ? page.subList(0, limit) : page;
        Map<Long, MutableLocality> result = new LinkedHashMap<>();
        for (var row : localities) {
            result.put(row.id(), new MutableLocality(row));
        }
        if (result.isEmpty()) {
            return new ExportPage(0, limit, offset, false, categories, List.of());
        }

        List<Long> ids = List.copyOf(result.keySet());
        int remaining = MAX_RELATED_RECORDS;
        if (categories.contains("names")) {
            var rows = repository.findNames(ids, remaining, budget);
            remaining -= rows.size();
            rows.forEach(row -> result.get(row.villageId()).names.add(row.value()));
        }
        if (categories.contains("population")) {
            var rows = repository.findPopulation(ids, remaining, budget);
            remaining -= rows.size();
            rows.forEach(row -> result.get(row.villageId()).population.add(row.value()));
        }
        if (categories.contains("history")) {
            var rows = repository.findHistory(ids, remaining, budget);
            remaining -= rows.size();
            rows.forEach(row -> result.get(row.villageId()).history.add(row.value()));
        }
        if (categories.contains("sources")) {
            var rows = repository.findSources(ids, remaining, budget);
            rows.forEach(row -> result.get(row.villageId()).sources.add(row.value()));
        }
        List<Locality> data = result.values().stream().map(MutableLocality::toDto).toList();
        return new ExportPage(data.size(), limit, offset, hasMore, categories, data);
    }

    /** Parses requested categories; null selects all categories, and locality data is always included. */
    public static List<String> parseCategories(String requested) {
        if (requested == null) return ALL_CATEGORIES;
        if (requested.isBlank()) throw new ValidationException("At least one export category is required");
        Set<String> parsed = java.util.Arrays.stream(requested.split(",", -1))
                .map(String::trim).map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        if (parsed.contains("all")) {
            if (parsed.size() != 1) throw new ValidationException("Use 'all' by itself when selecting categories");
            return ALL_CATEGORIES;
        }
        if (parsed.stream().anyMatch(value -> value.isEmpty() || !ALL_CATEGORIES.contains(value))) {
            throw new ValidationException("Invalid export category (localities, names, population, history, sources)");
        }
        if (!parsed.contains("localities")) {
            var withLocalities = new java.util.LinkedHashSet<String>();
            withLocalities.add("localities");
            withLocalities.addAll(parsed);
            parsed = withLocalities;
        }
        return ALL_CATEGORIES.stream().filter(parsed::contains).toList();
    }

    private static final class MutableLocality {
        private final LocalityExportRepository.LocalityRow row;
        private final List<Name> names = new ArrayList<>();
        private final List<Population> population = new ArrayList<>();
        private final List<History> history = new ArrayList<>();
        private final List<Source> sources = new ArrayList<>();

        private MutableLocality(LocalityExportRepository.LocalityRow row) {
            this.row = row;
        }

        private Locality toDto() {
            return new Locality(row.id(), row.nameAr(), row.nameEn(), row.governorate(), row.localityType(),
                    row.historicalStatus(), row.historicalDistrict(), row.geographicRegion(),
                    row.latitude() != null && row.longitude() != null, row.latitude(), row.longitude(),
                    row.locationSource(), List.copyOf(names), List.copyOf(population),
                    List.copyOf(history), List.copyOf(sources));
        }
    }
}
