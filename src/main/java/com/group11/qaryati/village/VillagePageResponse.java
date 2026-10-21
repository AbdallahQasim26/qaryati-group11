
package com.group11.qaryati.village;

import java.util.List;

public record VillagePageResponse(
        List<VillageResponse> villages,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
