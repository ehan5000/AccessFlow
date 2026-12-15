package com.accessflow.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * All business code reads time from this {@link Clock} rather than {@code Instant.now()}, so
 * expiry, lockout and reporting behaviour can be tested deterministically.
 */
@Configuration
public class TimeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
