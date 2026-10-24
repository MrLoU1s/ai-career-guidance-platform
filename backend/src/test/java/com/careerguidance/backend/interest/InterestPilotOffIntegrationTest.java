package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
import com.careerguidance.backend.auth.AdministratorBootstrap;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;
import com.jayway.jsonpath.JsonPath;

/**
 * The pilot's setting is off unless the researcher turns it on (Decision 89(d)): the check does not offer the box, and a request that
 * ticks it anyway writes no row. The default is the one every deployment starts with.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
class InterestPilotOffIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AdministratorBootstrap bootstrap;
    @Autowired
    private InterestItems instrument;

    private String amara;

    @BeforeEach
    void freshState() throws Exception {
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE interest_pilot_responses");
        bootstrap.run(null);
        User student = User.newStudent("amara@strathmore.edu", Instant.now());
        student.changePassword(passwordEncoder.encode("student-password"));
        users.save(student);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"amara@strathmore.edu\",\"password\":\"student-password\"}")).andReturn().getResponse()
                .getContentAsString();
        amara = JsonPath.read(body, "$.accessToken");
    }

    @Test
    void theBoxIsNotOfferedAndATickedOneIsIgnored() throws Exception {
        mvc.perform(get("/api/interests/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pilotEnabled").value(false));
        List<Integer> answers = new ArrayList<>();
        instrument.items().forEach(item -> answers.add(item.type() == InterestType.INVESTIGATIVE ? 4 : 1));

        mvc.perform(put("/api/interests").header(HttpHeaders.AUTHORIZATION, "Bearer " + amara).contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\": " + answers + ", \"pilot\": true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(true));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_pilot_responses", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interest_results", Long.class)).isEqualTo(1);
    }
}
