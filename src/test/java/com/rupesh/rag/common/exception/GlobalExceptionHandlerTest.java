package com.rupesh.rag.common.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ExceptionThrowingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void mapsIllegalArgumentToBadRequest() throws Exception {
        mockMvc.perform(get("/test/illegal-argument"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("bad request"))
                .andExpect(jsonPath("$.instance").value("/test/illegal-argument"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void mapsAccessDeniedToForbidden() throws Exception {
        mockMvc.perform(get("/test/access-denied").header("X-Request-Id", "req-123"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("forbidden"))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.requestId").value("req-123"))
                .andExpect(header().string("X-Request-Id", "req-123"));
    }

    @Test
    void mapsNotFoundTo404() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("missing"))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void mapsIllegalStateToBadGateway() throws Exception {
        mockMvc.perform(get("/test/illegal-state"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("upstream failure"))
                .andExpect(jsonPath("$.code").value("UPSTREAM_FAILURE"));
    }

    @Test
    void mapsValidationErrorsToBadRequest() throws Exception {
        mockMvc.perform(get("/test/validation-error"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.query").exists());
    }

    @Test
    void hidesUnexpectedExceptionDetails() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @RestController
    @RequestMapping("/test")
    static class ExceptionThrowingController {

        @GetMapping("/illegal-argument")
        String illegalArgument() {
            throw new IllegalArgumentException("bad request");
        }

        @GetMapping("/access-denied")
        String accessDenied() {
            throw new AccessDeniedException("forbidden");
        }

        @GetMapping("/not-found")
        String notFound() {
            throw new ResourceNotFoundException("missing");
        }

        @GetMapping("/illegal-state")
        String illegalState() {
            throw new IllegalStateException("upstream failure");
        }

        @GetMapping("/unexpected")
        String unexpected() {
            throw new RuntimeException("sensitive detail");
        }

        @GetMapping("/validation-error")
        String validationError() throws Exception {
            SampleRequest request = new SampleRequest("");
            BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(request, "sampleRequest");
            bindingResult.addError(new FieldError("sampleRequest", "query", "must not be blank"));
            Method method = ExceptionThrowingController.class.getDeclaredMethod("validatedMethod", SampleRequest.class);
            throw new MethodArgumentNotValidException(new org.springframework.core.MethodParameter(method, 0), bindingResult);
        }

        String validatedMethod(@Valid SampleRequest request) {
            return request.query();
        }
    }

    private record SampleRequest(String query) {
    }
}
