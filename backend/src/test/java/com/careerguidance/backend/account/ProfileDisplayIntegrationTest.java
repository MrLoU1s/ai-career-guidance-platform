package com.careerguidance.backend.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.careerguidance.backend.PostgresTestcontainersConfiguration;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The student's name and how the app addresses them (the UI redesign, Decision 132): kept per account, read and changed only by its own
 * student (the account comes from the token), trimmed, cleared by a blank, bounded, and one student's change leaves another's alone.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class ProfileDisplayIntegrationTest {

    private static final String PASSWORD = "a student password";
    private static final String AMARA = "amara@strathmore.edu";
    private static final String BRIAN = "brian@strathmore.edu";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void freshState() {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        student(AMARA);
        student(BRIAN);
    }

    @Test
    void anAccountStartsWithNoNameAndIsAddressedByFirstName() throws Exception {
        mvc.perform(get("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(AMARA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(AMARA))
                .andExpect(jsonPath("$.name").doesNotExist()).andExpect(jsonPath("$.addressAs").value("FIRST_NAME"));
    }

    @Test
    void theNameIsTrimmedKeptAndClearedByABlankAndAnotherStudentIsUntouched() throws Exception {
        String amara = token(AMARA);
        change(amara, "  Amina   Wanjiru ", "FULL_NAME").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Amina Wanjiru"))
                .andExpect(jsonPath("$.addressAs").value("FULL_NAME"));
        mvc.perform(get("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara))
                .andExpect(jsonPath("$.name").value("Amina Wanjiru"));
        mvc.perform(get("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token(BRIAN)))
                .andExpect(jsonPath("$.name").doesNotExist()).andExpect(jsonPath("$.addressAs").value("FIRST_NAME"));
        change(amara, "   ", "NONE").andExpect(jsonPath("$.name").doesNotExist()).andExpect(jsonPath("$.addressAs").value("NONE"));
    }

    @Test
    void aNameOfMoreThanEightyCharactersIsRefusedAndAnUnknownWayOfAddressingIsRefused() throws Exception {
        String amara = token(AMARA);
        change(amara, "a".repeat(81), "FIRST_NAME").andExpect(status().isBadRequest());
        mvc.perform(put("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Amina\",\"addressAs\":\"SIR\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void itNeedsASignedInStudent() throws Exception {
        mvc.perform(get("/api/account/me")).andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions change(String token, String name, String addressAs) throws Exception {
        return mvc.perform(put("/api/account/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"addressAs\":\"" + addressAs + "\"}"));
    }

    private String token(String email) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private void student(String email) {
        User student = User.newStudent(email, Instant.now());
        student.changePassword(passwordEncoder.encode(PASSWORD));
        users.save(student);
    }
}
