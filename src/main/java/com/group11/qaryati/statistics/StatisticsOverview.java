package com.group11.qaryati.statistics;

import java.util.List;

/** Counts of stored Qaryati records, not a census of Palestinian villages. */
public record StatisticsOverview(
        long totalVillages, long villagesWithCoordinates, long villagesWithPopulationRecords,
        long populationRecords, long historicalEvents, long landmarks, long sources,
        long villageSourceReferences, List<GovernorateCount> villagesByGovernorate,
        List<PopulationYearCount> populationByYear) {
    public record GovernorateCount(String governorate, long villages) { }
    public record PopulationYearCount(int year, long records, long villages) { }
}
