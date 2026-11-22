package com.axcoaching.backend.global.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Single UTC server clock for createdAt/updatedAt (ERD 2.1: the server sets timestamps).
 * Services take it by constructor so unit tests can pass a fixed clock.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfiguration {
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
