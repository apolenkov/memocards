package org.apolenkov.application.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Replaces the application clock with a {@link MutableClock} in an integration test context.
 */
@TestConfiguration
public class MutableClockConfiguration {

    /**
     * The clock tests set to the day they need. It is a {@link java.time.Clock} and takes the place of the
     * application clock.
     *
     * @return a mutable clock
     */
    @Bean
    @Primary
    public MutableClock mutableClock() {
        return new MutableClock();
    }
}
