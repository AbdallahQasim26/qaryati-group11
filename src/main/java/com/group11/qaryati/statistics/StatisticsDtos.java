package com.group11.qaryati.statistics;

import java.util.List;

public final class StatisticsDtos {
    private StatisticsDtos() { }

    public record GovernorateCount(String governorate, long villages, long locatedVillages) { }

    /** A village with at least two distinct record years, so a trend can honestly be drawn. */
    public record PopulationTrendVillage(Long id, String nameAr, String nameEn, long years) { }

    public record Overview(
            long totalVillages,
            long locatedVillages,
            long villagesWithHistory,
            long villagesWithPopulation,
            long historyEvents,
            long populationRecords,
            long landmarks,
            long sources,
            List<GovernorateCount> governorates,
            List<PopulationTrendVillage> populationTrendVillages) { }
}
