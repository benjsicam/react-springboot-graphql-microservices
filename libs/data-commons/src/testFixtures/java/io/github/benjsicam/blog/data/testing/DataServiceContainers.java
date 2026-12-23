package io.github.benjsicam.blog.data.testing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The database and the read cache of a service's integration tests, as the services run with them: PostgreSQL and
 * Redis, in containers that the test context starts and connects the service to.
 */
@TestConfiguration(proxyBeanMethods = false)
public class DataServiceContainers {

    public static final DockerImageName POSTGRES = DockerImageName.parse("postgres:19-alpine");

    public static final DockerImageName REDIS = DockerImageName.parse("redis:8.12-alpine");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(POSTGRES);
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>(REDIS).withExposedPorts(6379);
    }

    /** The migrations, which connect apart from the service's queries (spring.flyway.url), go to the same database. */
    @Bean
    DynamicPropertyRegistrar migrationsToTheTestDatabase(PostgreSQLContainer postgres) {
        return registry -> {
            registry.add("spring.flyway.url", postgres::getJdbcUrl);
            registry.add("spring.flyway.user", postgres::getUsername);
            registry.add("spring.flyway.password", postgres::getPassword);
        };
    }
}
