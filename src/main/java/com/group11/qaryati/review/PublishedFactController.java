package com.group11.qaryati.review;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Published facts and their revision only; pending proposals are never read here. */
@RestController
@RequestMapping("/api/v1/villages/{villageId}/facts")
public class PublishedFactController {
    private final FactProposalService facts;
    public PublishedFactController(FactProposalService facts) { this.facts=facts; }
    @GetMapping("/{category}/{recordId}")
    public FactProposalService.PublishedFact fact(@PathVariable Long villageId,@PathVariable String category,
            @PathVariable Long recordId) {
        return facts.inspect(villageId,category,recordId);
    }
}
