// The search: an OpenSearch index of the posts, comments and users (by name), kept up to date from the services'
// search feeds, and searched over gRPC.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:grpc-commons"))
    implementation("org.springframework.boot:spring-boot-starter-grpc-client")
    implementation("org.springframework.boot:spring-boot-starter-jackson")

    testImplementation("org.springframework.boot:spring-boot-starter-grpc-server-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
}
