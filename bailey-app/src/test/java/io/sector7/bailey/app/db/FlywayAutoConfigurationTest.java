package io.sector7.bailey.app.db;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que a AUTOCONFIGURACAO do Spring Boot roda as migracoes Flyway de
 * verdade no boot da aplicacao - diferente de FlywayMigrationTest, que so
 * prova que a biblioteca Flyway sabe migrar quando chamada direto.
 *
 * Achado validando docker-compose de ponta a ponta: Spring Boot 4 moveu
 * essa autoconfiguracao de spring-boot-autoconfigure para o modulo
 * dedicado spring-boot-starter-flyway. Com so flyway-core (sem esse
 * starter) no classpath, a aplicacao sobe normal, sem erro nenhum, e
 * nenhuma migracao roda - silenciosamente. Este teste existe para nunca
 * mais passar por essa lacuna sem ser notado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@Import(TestAiStubsConfiguration.class)
@TestPropertySource(properties = "spring.flyway.enabled=true")
class FlywayAutoConfigurationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // application.yml de teste aponta para o driver do H2 por padrao.
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void springBootAppliesTheFlywayMigrationsOnStartupWithoutAnyManualFlywayCall() {
        long appliedMigrations = jdbcClient.sql("SELECT count(*) FROM flyway_schema_history")
                .query(Long.class)
                .single();
        assertThat(appliedMigrations).isGreaterThanOrEqualTo(4L);

        // bots: 1, nao 0 - BotBootstrap (feature/app-bot-bootstrap) semeia a linha
        // do bot configurado automaticamente no boot, condicional ao mesmo
        // spring.flyway.enabled=true que este teste liga.
        assertThat(jdbcClient.sql("SELECT count(*) FROM bots").query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbcClient.sql("SELECT count(*) FROM api_keys").query(Long.class).single()).isEqualTo(0L);
    }
}
