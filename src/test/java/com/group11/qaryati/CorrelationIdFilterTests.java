package com.group11.qaryati;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for request correlation ID tracing and propagation.
 *
 * @author AliFoq
 */
@SpringBootTest
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class CorrelationIdFilterTests {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry p) throws Exception {
        QaryatiApplicationTests.database(p);
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void generatesCorrelationIdWhenMissing() throws Exception {
        mvc.perform(get("/api/v1/villages"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-ID"))
                .andExpect(header().string("X-Correlation-ID",
                        matchesPattern("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")));
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void preservesExistingCorrelationIdHeader() throws Exception {
        String customId = "trace-client-abc-123";
        mvc.perform(get("/api/v1/villages")
                        .header("X-Correlation-ID", customId))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-ID", customId));
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void fallsBackToRequestIdHeader() throws Exception {
        String requestId = "req-service-mesh-456";
        mvc.perform(get("/api/v1/villages")
                        .header("X-Request-ID", requestId))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-ID", requestId));
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void sanitizesUnsafeCorrelationIdWithFreshUuid() throws Exception {
        String unsafeHeader = "malicious\r\nX-Injected-Header: evil";
        mvc.perform(get("/api/v1/villages")
                        .header("X-Correlation-ID", unsafeHeader))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-ID",
                        matchesPattern("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")));
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void propagatesCorrelationIdOnErrorsAndUnauthenticatedEndpoints() throws Exception {
        mvc.perform(get("/api/v1/villages/99999999"))
                .andExpect(status().isNotFound())
                .andExpect(header().exists("X-Correlation-ID"));

        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Correlation-ID"));
    }
}
