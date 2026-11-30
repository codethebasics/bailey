package io.sector7.bailey.app.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitPropertiesTest {

    @Test
    void bindsCapacityAndRefillPeriod() {
        new ApplicationContextRunner()
                .withUserConfiguration(RateLimitConfiguration.class)
                .withPropertyValues(
                        "bailey.rate-limit.capacity=60",
                        "bailey.rate-limit.refill-period=PT1M")
                .run(context -> {
                    assertThat(context).hasSingleBean(RateLimitProperties.class);
                    RateLimitProperties properties = context.getBean(RateLimitProperties.class);
                    assertThat(properties.capacity()).isEqualTo(60);
                    assertThat(properties.refillPeriod()).isEqualTo(Duration.ofMinutes(1));
                });
    }
}
