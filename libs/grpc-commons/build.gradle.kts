// What every gRPC microservice shares: request ids in the logs, one log line per call, the gRPC status of every error,
// the standard health service, and traces that leave out health checks.
plugins {
    id("blog.library-conventions")
}

dependencies {
    api(project(":libs:proto"))
    api("org.springframework.boot:spring-boot-starter-grpc-server")
    // The standard health service (grpc.health.v1), which Spring Boot fills from its health indicators
    api("io.grpc:grpc-services")
    api("org.springframework.boot:spring-boot-starter-actuator")
    api("org.springframework.boot:spring-boot-starter-opentelemetry")

    testImplementation("org.springframework.boot:spring-boot-starter-grpc-server-test")
    testImplementation("io.grpc:grpc-inprocess")
}
