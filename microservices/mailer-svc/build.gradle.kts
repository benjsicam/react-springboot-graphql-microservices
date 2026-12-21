// The mailer: renders a fixed set of templates and sends each to one address over SMTP, for the gateway.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:grpc-commons"))
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("org.springframework.boot:spring-boot-starter-jackson")

    testImplementation("org.springframework.boot:spring-boot-starter-grpc-server-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
}
