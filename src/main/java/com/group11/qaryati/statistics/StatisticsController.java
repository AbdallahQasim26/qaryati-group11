package com.group11.qaryati.statistics;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/statistics")
public class StatisticsController {
    private final StatisticsService statistics;

    public StatisticsController(StatisticsService statistics) { this.statistics = statistics; }

    @GetMapping("/overview")
    public StatisticsOverview overview() { return statistics.overview(); }
}
