package com.group11.qaryati.quality;

import java.math.BigDecimal;
import java.util.List;

/** Public shapes for completeness reports. Values describe published records only. */
public final class CompletenessDtos {
    private CompletenessDtos() { }

    public record CriterionResult(String code, String label, String status, int weight,
            int pointsAwarded, long evidenceCount) { }

    public record SourceCategoryCoverage(String category, long references, long referencesWithoutValidSource) { }

    public record SourceCoverage(long references, long validReferences, long referencesWithoutValidSource,
            List<SourceCategoryCoverage> byCategory) { }

    public record LocalityCompleteness(Long villageId, String nameAr, String nameEn, String governorate,
            int score, List<CriterionResult> criteria, List<String> missingCategories,
            List<String> notApplicableCategories, SourceCoverage sourceCoverage,
            List<String> suggestions, boolean factualAccuracyAssessed, String accuracyLimit,
            String applicabilityLimit) { }

    public record LocalityCompletenessItem(Long villageId, String nameAr, String nameEn,
            String governorate, int score, List<String> missingCategories) { }

    public record CriterionCoverage(String code, String label, long completeLocalities,
            long missingLocalities, BigDecimal coveragePercent) { }

    public record CatalogCompleteness(long localities, BigDecimal averageScore, long completeLocalities,
            long incompleteLocalities, long sourceReferences, long referencesWithoutValidSource,
            List<CriterionCoverage> criteria, List<SourceCategoryCoverage> sourceCoverageByCategory) { }

    public record GovernorateCompleteness(String governorate, long localities, BigDecimal averageScore,
            long completeLocalities) { }
}
