package io.sector7.bailey.app.config;

import io.sector7.bailey.app.observability.ObservabilityFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class ObservabilityConfiguration {

    @Bean
    public FilterRegistrationBean<ObservabilityFilter> observabilityFilter(BotProperties botProperties) {
        FilterRegistrationBean<ObservabilityFilter> registration =
                new FilterRegistrationBean<>(new ObservabilityFilter(botProperties));
        // antes da cadeia do Spring Security, para que todo log (inclusive 401/403) tenha traceId/botId.
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
