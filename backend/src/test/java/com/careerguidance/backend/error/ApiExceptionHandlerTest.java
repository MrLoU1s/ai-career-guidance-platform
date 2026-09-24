package com.careerguidance.backend.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The agreed error shape: RFC 9457 Problem Details, with field-level errors for validation.
 * A test-only controller stands in for the real ones, which arrive in later stages.
 */
@WebMvcTest(controllers = ApiExceptionHandlerTest.ProbeController.class)
@Import({ ApiExceptionHandler.class, ApiExceptionHandlerTest.ProbeController.class })
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

    record ProbeRequest(@NotBlank @Email String email, @NotBlank @Size(min = 8, max = 64) String password) {
    }

    @RestController
    static class ProbeController {

        @PostMapping("/api/probe")
        void accept(@Valid @RequestBody ProbeRequest request) {
            // validation is the behaviour under test
        }

        @PostMapping("/api/boom")
        void fail() {
            throw new IllegalStateException("internal detail that must not leak");
        }
    }

    @Test
    void invalidFieldsAreNamedOneByOne() throws Exception {
        mvc.perform(post("/api/probe").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("One or more fields are invalid."))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'password')]").exists());
    }

    @Test
    void rejectedValuesAreNeverEchoed() throws Exception {
        mvc.perform(post("/api/probe").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@strathmore.edu\",\"password\":\"hunter2\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("hunter2"))));
    }

    @Test
    void malformedJsonIsAProblemNotAStackTrace() throws Exception {
        mvc.perform(post("/api/probe").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void unknownPathIsAProblem() throws Exception {
        mvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unexpectedFailureSaysNothingAboutInternals() throws Exception {
        mvc.perform(post("/api/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Something went wrong. Please try again."))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("internal detail"))));
    }
}
