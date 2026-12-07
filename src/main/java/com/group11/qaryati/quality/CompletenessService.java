package com.group11.qaryati.quality;

import com.group11.qaryati.common.exception.ResourceNotFoundException;
import com.group11.qaryati.quality.CompletenessDtos.CatalogCompleteness;
import com.group11.qaryati.quality.CompletenessDtos.CriterionCoverage;
import com.group11.qaryati.quality.CompletenessDtos.CriterionResult;
import com.group11.qaryati.quality.CompletenessDtos.GovernorateCompleteness;
import com.group11.qaryati.quality.CompletenessDtos.LocalityCompleteness;
import com.group11.qaryati.quality.CompletenessDtos.LocalityCompletenessItem;
import com.group11.qaryati.quality.CompletenessDtos.SourceCategoryCoverage;
import com.group11.qaryati.quality.CompletenessDtos.SourceCoverage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A transparent presence and source-traceability score. It does not evaluate factual accuracy. */
@Service
@PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CompletenessService {
    private static final List<CriterionDefinition> CRITERIA = List.of(
            new CriterionDefinition("ARABIC_NAME", "Arabic name"),
            new CriterionDefinition("ENGLISH_NAME", "English name"),
            new CriterionDefinition("COORDINATES", "Geographic coordinates"),
            new CriterionDefinition("POPULATION", "Population record"),
            new CriterionDefinition("HISTORICAL_INFORMATION", "Historical information"),
            new CriterionDefinition("CULTURAL_HERITAGE", "Cultural heritage record"),
            new CriterionDefinition("AGRICULTURE", "Agricultural information"),
            new CriterionDefinition("PUBLIC_FACILITIES", "Public facility record"),
            new CriterionDefinition("PHOTOGRAPHS", "Approved photograph"),
            new CriterionDefinition("DOCUMENTARY_SOURCES", "Traceable locality source"));
    private static final Map<String, String> SUGGESTIONS = Map.ofEntries(
            Map.entry("ARABIC_NAME", "Add a non-empty Arabic locality name."),
            Map.entry("ENGLISH_NAME", "Add an English locality name or reviewed transliteration."),
            Map.entry("COORDINATES", "Add both latitude and longitude; do not use a single coordinate."),
            Map.entry("POPULATION", "Add a sourced population observation; a verified zero is a valid value."),
            Map.entry("HISTORICAL_INFORMATION", "Add a historical overview or a sourced history event."),
            Map.entry("CULTURAL_HERITAGE", "Add a sourced cultural heritage record."),
            Map.entry("AGRICULTURE", "Add a sourced agricultural record."),
            Map.entry("PUBLIC_FACILITIES", "Add a sourced public facility record."),
            Map.entry("PHOTOGRAPHS", "Add a photograph after it passes the existing review process."),
            Map.entry("DOCUMENTARY_SOURCES", "Link at least one traceable source to the locality."));

    private static final String ACCURACY_LIMIT =
            "The score measures field presence and source traceability only; it does not assess factual accuracy.";
    private static final String APPLICABILITY_LIMIT =
            "The database has no explicit not-applicable declaration. Empty categories are reported as missing; none are inferred as not applicable.";

    private final CompletenessRepository repository;

    public CompletenessService(CompletenessRepository repository) { this.repository = repository; }

    public LocalityCompleteness locality(long villageId) {
        if (villageId < 1) throw QualityAccess.bad("Invalid village ID");
        var row = repository.find(villageId).orElseThrow(() -> new ResourceNotFoundException("Village not found"));
        return detailed(row);
    }

    public CatalogCompleteness summary() {
        var totals = repository.totals();
        var coverage = totalSourceCoverage(repository.sourceCoverage(null));
        return new CatalogCompleteness(totals.localities(), totals.averageScore(), totals.completeLocalities(),
                totals.incompleteLocalities(), coverage.references(), coverage.referencesWithoutValidSource(),
                fullCriterionCoverage(repository.criteria()), coverage.byCategory());
    }

    public List<GovernorateCompleteness> byGovernorate() { return repository.byGovernorate(); }

    public QualityDtos.Page<LocalityCompletenessItem> localities(int minScore, int maxScore, int page, int size) {
        validateFilters(minScore, maxScore);
        QualityAccess.validatePage(page, size);
        long total = repository.count(minScore, maxScore);
        List<LocalityCompletenessItem> rows = repository.page(minScore, maxScore, size, (long) page * size)
                .stream().map(row -> new LocalityCompletenessItem(row.villageId(), row.nameAr(), row.nameEn(),
                        row.governorate(), row.score(), missingCategories(row))).toList();
        return QualityDtos.Page.of(rows, page, size, total);
    }

    static String label(String code) {
        return CRITERIA.stream().filter(criterion -> criterion.code().equals(code))
                .map(CriterionDefinition::label).findFirst().orElse(code);
    }

    private LocalityCompleteness detailed(CompletenessRepository.Row row) {
        List<CriterionResult> criteria = results(row);
        List<String> missing = criteria.stream().filter(c -> c.status().equals("MISSING"))
                .map(CriterionResult::code).toList();
        SourceCoverage sourceCoverage = totalSourceCoverage(repository.sourceCoverage(row.villageId()));
        List<String> suggestions = new ArrayList<>();
        for (String category : missing) suggestions.add(SUGGESTIONS.get(category));
        if (sourceCoverage.referencesWithoutValidSource() > 0) {
            suggestions.add("Repair or add source links for the published observations listed in sourceCoverage.");
        }
        return new LocalityCompleteness(row.villageId(), row.nameAr(), row.nameEn(), row.governorate(), row.score(),
                criteria, missing, List.of(), sourceCoverage, List.copyOf(suggestions), false,
                ACCURACY_LIMIT, APPLICABILITY_LIMIT);
    }

    private static List<CriterionResult> results(CompletenessRepository.Row row) {
        List<CriterionResult> results = new ArrayList<>(CRITERIA.size());
        for (CriterionDefinition definition : CRITERIA) {
            long evidence = switch (definition.code()) {
                case "ARABIC_NAME" -> row.arabicName() ? 1 : 0;
                case "ENGLISH_NAME" -> row.englishName() ? 1 : 0;
                case "COORDINATES" -> row.coordinates() ? 1 : 0;
                case "POPULATION" -> row.populationRecords();
                case "HISTORICAL_INFORMATION" -> row.historicalEvidence();
                case "CULTURAL_HERITAGE" -> row.culturalHeritageRecords();
                case "AGRICULTURE" -> row.agricultureRecords();
                case "PUBLIC_FACILITIES" -> row.facilityRecords();
                case "PHOTOGRAPHS" -> row.photographRecords();
                case "DOCUMENTARY_SOURCES" -> row.validDocumentarySources();
                default -> throw new IllegalStateException("Unknown completeness criterion " + definition.code());
            };
            boolean complete = evidence > 0;
            results.add(new CriterionResult(definition.code(), definition.label(), complete ? "COMPLETE" : "MISSING",
                    10, complete ? 10 : 0, evidence));
        }
        return List.copyOf(results);
    }

    private static List<String> missingCategories(CompletenessRepository.Row row) {
        return results(row).stream().filter(result -> result.status().equals("MISSING"))
                .map(CriterionResult::code).toList();
    }

    private static List<CriterionCoverage> fullCriterionCoverage(List<CriterionCoverage> found) {
        Map<String, CriterionCoverage> byCode = new LinkedHashMap<>();
        found.forEach(item -> byCode.put(item.code(), item));
        return CRITERIA.stream().map(definition -> byCode.getOrDefault(definition.code(),
                new CriterionCoverage(definition.code(), definition.label(), 0, 0, BigDecimal.ZERO))).toList();
    }

    private static SourceCoverage totalSourceCoverage(List<SourceCategoryCoverage> categories) {
        long references = categories.stream().mapToLong(SourceCategoryCoverage::references).sum();
        long unresolved = categories.stream().mapToLong(SourceCategoryCoverage::referencesWithoutValidSource).sum();
        return new SourceCoverage(references, references - unresolved, unresolved, categories);
    }

    private static void validateFilters(int minScore, int maxScore) {
        if (minScore < 0 || minScore > 100 || maxScore < 0 || maxScore > 100 || minScore > maxScore) {
            throw QualityAccess.bad("Completeness range must satisfy 0 <= minScore <= maxScore <= 100");
        }
    }

    private record CriterionDefinition(String code, String label) { }
}
