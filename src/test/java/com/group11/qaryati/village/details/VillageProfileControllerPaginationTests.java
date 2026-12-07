package com.group11.qaryati.village.details;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class VillageProfileControllerPaginationTests {
    private final VillageProfileService service = mock(VillageProfileService.class);
    private final MockMvc mvc = standaloneSetup(new VillageProfileController(service)).build();

    @Test
    void historyEndpointDefaultsToOneHundredRecords() throws Exception {
        when(service.getHistory(42L, 100, 0)).thenReturn(List.of());

        mvc.perform(get("/api/v1/villages/42/history"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(service).getHistory(42L, 100, 0);
    }
}
