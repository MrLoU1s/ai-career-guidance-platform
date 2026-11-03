package com.careerguidance.backend.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.user.Role;
import com.careerguidance.backend.user.User;
import com.careerguidance.backend.user.UserRepository;

/**
 * FR-01 rule 9: UC-07 to UC-10 all require "an administrator account", and nothing else can create
 * the first one, because FR-09's account management is itself administrator-only. At start-up, and
 * only when no administrator exists, one is created from the environment. The password is never logged.
 */
@Component
public class AdministratorBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdministratorBootstrap.class);

    private final AdminProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AdministratorBootstrap(AdminProperties properties, UserRepository users, PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByRole(Role.ADMINISTRATOR)) {
            return;
        }
        if (!properties.isConfigured()) {
            log.warn("No administrator account exists and ADMIN_EMAIL / ADMIN_INITIAL_PASSWORD are not set.");
            return;
        }
        // The same rule as every other password (Decision 100(a)); the message names what is missing, never the value.
        String refused = PasswordRules.message(PasswordRules.unmet(properties.initialPassword(), properties.email()));
        if (refused != null) {
            throw new IllegalStateException("ADMIN_INITIAL_PASSWORD does not meet the password rule: " + refused);
        }
        users.save(User.newAdministrator(properties.email(), passwordEncoder.encode(properties.initialPassword())));
        log.info("Created the first administrator account from the environment.");
    }
}
