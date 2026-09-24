package com.careerguidance.backend.account;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * {@link EnableAsync} is what lets {@link AccountMailer} send after the response instead of during it.
 * Without it {@code @Async} would silently run on the request thread.
 */
@Configuration
@EnableAsync
@EnableConfigurationProperties(AccountProperties.class)
class AccountConfig {
}
