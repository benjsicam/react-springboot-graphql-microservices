// The GraphQL API gateway: the only service that clients reach. It serves the GraphQL API over HTTP and WebSocket,
// signs users in, and calls the gRPC microservices.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:proto"))
    implementation("org.springframework.boot:spring-boot-starter-graphql")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-grpc-client")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    // Signs and checks the access and refresh tokens (Nimbus JOSE + JWT)
    implementation("org.springframework.security:spring-security-oauth2-jose")
    // The standard gRPC health service (grpc.health.v1), which the readiness probe asks every backend
    implementation("io.grpc:grpc-services")

    testImplementation("org.springframework.boot:spring-boot-starter-graphql-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("io.grpc:grpc-inprocess")
    testImplementation("io.grpc:grpc-testing")
}
