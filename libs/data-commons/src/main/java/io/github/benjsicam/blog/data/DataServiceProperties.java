package io.github.benjsicam.blog.data;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param schema the database schema of the service's tables (DB_SCHEMA)
 * @param cacheTtl how long a record stays in the read cache (CACHE_TTL_SECONDS)
 */
@ConfigurationProperties("blog.data")
public record DataServiceProperties(String schema, Duration cacheTtl) {

    public DataServiceProperties {
        schema = schema == null || schema.isEmpty() ? "public" : schema;
        cacheTtl = cacheTtl == null ? Duration.ofSeconds(300) : cacheTtl;
    }
}
