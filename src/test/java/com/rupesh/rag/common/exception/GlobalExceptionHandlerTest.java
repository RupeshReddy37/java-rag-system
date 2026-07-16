package com.rupesh.rag.common.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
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
                .andExpect(jsonPath("$.message").value("bad request"))
                .andExpect(jsonPath("$.path").value("/test/illegal-argument"));
    }

    @Test
    void mapsAccessDeniedToForbidden() throws Exception {
        mockMvc.perform(get("/test/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("forbidden"));
    }

    @Test
    void mapsNotFoundTo404() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("missing"));
    }

    @Test
    void mapsIllegalStateToBadGateway() throws Exception {
        mockMvc.perform(get("/test/illegal-state"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("upstream failure"));
    }

    @Test
    void mapsValidationErrorsToBadRequest() throws Exception {
        mockMvc.perform(get("/test/validation-error"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.details.query").exists());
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
