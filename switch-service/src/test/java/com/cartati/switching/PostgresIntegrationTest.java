package com.cartati.switching;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base des tests d'intégration : un PostgreSQL et un Redis (mêmes images que l'environnement commun) pour
 * toute la suite, démarrés une fois et partagés par le contexte Spring mis en cache. Flyway y rejoue les
 * migrations, puis Hibernate les valide (ddl-auto=validate). Docker est donc requis par {@code mvn verify}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class PostgresIntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection(name = "redis")
    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @Autowired
    private StringRedisTemplate fraudCounters;

    /** Compteurs anti-fraude remis à zéro : les tests réutilisent les mêmes cartes, bien plus de 20 fois par minute. */
    @BeforeEach
    void resetFraudCounters() {
        var keys = fraudCounters.keys("cartati:switch:fraud:*");
        if (keys != null && !keys.isEmpty()) {
            fraudCounters.delete(keys);
        }
    }
}
