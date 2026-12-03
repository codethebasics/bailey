package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.sector7.bailey.adapters.events.outbox.PostgresOutboxEventPublisher;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.adapters.store.postgres.PostgresConversationStore;
import io.sector7.bailey.adapters.tx.SpringTransactionRunner;
import io.sector7.bailey.app.observability.MetricsEventPublisher;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.TransactionRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/** Monta os adapters de persistencia (Postgres) definidos nas suas respectivas features. */
@Configuration
public class PersistenceConfiguration {

    @Bean
    public JdbcClient jdbcClient(DataSource dataSource) {
        return JdbcClient.create(dataSource);
    }

    @Bean
    public ConversationStore conversationStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        return new PostgresConversationStore(jdbcClient, objectMapper);
    }

    @Bean
    public EventPublisher eventPublisher(JdbcClient jdbcClient, ObjectMapper objectMapper, MeterRegistry meterRegistry) {
        return new MetricsEventPublisher(new PostgresOutboxEventPublisher(jdbcClient, objectMapper), meterRegistry);
    }

    @Bean
    public WebhookSubscriptionRepository webhookSubscriptionRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        return new WebhookSubscriptionRepository(jdbcClient, objectMapper);
    }

    @Bean
    public TransactionRunner transactionRunner(PlatformTransactionManager transactionManager) {
        return new SpringTransactionRunner(new TransactionTemplate(transactionManager));
    }
}
