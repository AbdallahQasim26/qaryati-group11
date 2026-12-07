package com.group11.qaryati.common;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.group11.qaryati.common.exception.ValidationException;
import static org.assertj.core.api.Assertions.*;

class CommonUtilitiesTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void securityErrorsWritesValidRfc7807JsonAndEscapesMessages() throws Exception {
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-sec-1");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/edit-requests");
        MockHttpServletResponse response = new MockHttpServletResponse();

        SecurityErrors.write(request, response, 403, "Cross-site \"quote\" & \\slash refused");

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        JsonNode root = JSON.readTree(response.getContentAsString());
        assertThat(root.get("type").stringValue()).isEqualTo("about:blank");
        assertThat(root.get("title").stringValue()).isEqualTo("Forbidden");
        assertThat(root.get("status").asInt()).isEqualTo(403);
        assertThat(root.get("detail").stringValue()).isEqualTo("Cross-site \"quote\" & \\slash refused");
        assertThat(root.get("message").stringValue()).isEqualTo("Cross-site \"quote\" & \\slash refused");
        assertThat(root.get("error").stringValue()).isEqualTo("Cross-site \"quote\" & \\slash refused");
        assertThat(root.get("instance").stringValue()).isEqualTo("/api/v1/edit-requests");
        assertThat(root.get("correlationId").stringValue()).isEqualTo("corr-sec-1");
        assertThat(root.get("time").stringValue()).isNotBlank();
        assertThat(root.get("timestamp").stringValue()).isNotBlank();
    }

    @Test
    void inputSanitizerAndPageValidationEnforceBoundsSafely() {
        assertThat(InputSanitizer.trimOrEmpty("  Ram\u0000allah  ")).isEqualTo("Ramallah");
        assertThat(InputSanitizer.trimOrEmpty(null)).isEmpty();
        assertThat(InputSanitizer.trimToNull(" \u0000  ")).isNull();
        assertThat(InputSanitizer.trimToNull("  Note  ")).isEqualTo("Note");
        assertThatThrownBy(() -> InputSanitizer.cleanBounded("abcd", 3, "name"))
                .isInstanceOf(ValidationException.class);

        assertThatCode(() -> PageValidation.validatePage(0, 50, 50)).doesNotThrowAnyException();
        assertThatThrownBy(() -> PageValidation.validatePage(-1, 10, 50))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> PageValidation.validatePage(0, 51, 50))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid page or size");
        assertThatThrownBy(() -> PageValidation.validatePage(Integer.MAX_VALUE, 50, 50))
                .isInstanceOf(ValidationException.class);

        PageResponse<String> page = PageResponse.of(new PageImpl<>(List.of("a", "b"), PageRequest.of(0, 2), 5));
        assertThat(page.items()).containsExactly("a", "b");
        assertThat(page.totalItems()).isEqualTo(5);
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.hasNext()).isTrue();
    }
}
