package com.group11.qaryati.statistics;

import java.util.List;

/** Counts of stored Qaryati records, not a census of Palestinian villages. */
public record StatisticsOverview(
        long totalVillages, long villagesWithCoordinates, long villagesWithPopulationRecords,
        long populationRecords, long historicalEvents, long landmarks, long sources,
        long villageSourceReferences, List<GovernorateCount> villagesByGovernorate,
        List<PopulationYearCount> populationByYear,
        long villagesWithHistory, List<StatisticsDtos.GovernorateCount> governorates,
        List<StatisticsDtos.PopulationTrendVillage> populationTrendVillages,
        List<ClassificationCount> localityTypes, List<ClassificationCount> historicalStatuses,
        long verifiedCoordinates, List<GovernorateCount> historicalDistricts,
        List<PopulationSourceCount> populationBySource) {
    public record ClassificationCount(String value,long count) { }
    public record PopulationSourceCount(int year,String observationType,String sourceTitle,String sourceUrl,long records,long localities) { }
    // Preserve the public JSON identifiers shipped by both implementations.
    @com.fasterxml.jackson.annotation.JsonProperty("locatedVillages")
    public long locatedVillages() { return villagesWithCoordinates; }
    @com.fasterxml.jackson.annotation.JsonProperty("villagesWithPopulation")
    public long villagesWithPopulation() { return villagesWithPopulationRecords; }
    @com.fasterxml.jackson.annotation.JsonProperty("historyEvents")
    public long historyEvents() { return historicalEvents; }
    public record GovernorateCount(String governorate, long villages) { }
    public record PopulationYearCount(int year, long records, long villages) { }
}
