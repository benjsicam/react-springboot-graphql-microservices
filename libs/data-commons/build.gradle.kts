// What users-svc, posts-svc and comments-svc share: where/orderBy queries over JPA, cursor pagination, the Redis read
// cache of records by id, and the search feed (the transactional outbox that search-svc follows).
plugins {
    id("blog.library-conventions")
    // The Testcontainers setup that the services' integration tests share
    `java-test-fixtures`
}

dependencies {
    api(project(":libs:grpc-commons"))
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-data-redis")
    api("org.springframework.boot:spring-boot-starter-flyway")
    api("org.springframework.boot:spring-boot-starter-jackson")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    // A span for each SQL statement, under the call that runs it
    api(libs.datasource.micrometer)

    testFixturesApi(platform(libs.spring.boot.bom))
    testFixturesApi("org.springframework.boot:spring-boot-starter-test")
    testFixturesApi("org.springframework.boot:spring-boot-testcontainers")
    testFixturesApi("org.springframework.boot:spring-boot-starter-grpc-server-test")
    testFixturesApi("org.testcontainers:testcontainers-postgresql")
    testFixturesApi("io.grpc:grpc-inprocess")
}
