package com.trading.market_service;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a throwaway real Postgres in Docker for tests. @ServiceConnection makes Spring Boot point
 * the datasource at it automatically, so tests never touch your dev database.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        // The same image as docker-compose: the migrations need TimescaleDB
        return new PostgreSQLContainer<>(DockerImageName.parse("timescale/timescaledb-ha:pg16")
                .asCompatibleSubstituteFor("postgres"));
    }
}
