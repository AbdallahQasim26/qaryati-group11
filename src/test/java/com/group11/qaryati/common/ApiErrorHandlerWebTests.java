package com.group11.qaryati.common;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ApiErrorHandlerWebTests {
    private final MockMvc mvc = standaloneSetup(new FailingController())
            .setControllerAdvice(new ApiErrorHandler())
            .build();

    @Test
    void frameworkServerErrorIsSerializedAsSafeProblemDetail() throws Exception {
        mvc.perform(get("/test/framework-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("Request failed"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("private table diagnostic"))));
    }

    @Test
    void missingRequiredParameterReturnsStableBadRequestProblem() throws Exception {
        mvc.perform(get("/test/required-parameter"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Invalid request format or parameter"));
    }

    @RestController
    static class FailingController {
        @GetMapping("/test/framework-error")
        void fail() {
            var body = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                    "private table diagnostic");
            throw new ErrorResponseException(HttpStatus.INTERNAL_SERVER_ERROR, body, null);
        }

        @GetMapping("/test/required-parameter")
        String requiredParameter(@RequestParam String value) {
            return value;
        }
    }
}
