// Every Java module: Java 27, Spring Boot's dependency versions, strict compilation, JUnit 6 and coverage.
plugins {
    java
    jacoco
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val springBootBom = libs.findLibrary("spring-boot-bom").get()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(27)
    }
}

dependencies {
    // The Spring Boot BOM pins every library that it knows, in every configuration, the annotation processors' too
    implementation(platform(springBootBom))
    annotationProcessor(platform(springBootBom))
    testImplementation(platform(springBootBom))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 27
    // -parameters: Spring binds GraphQL arguments and configuration properties by parameter name
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing,-serial,-try"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Mockito attaches its agent explicitly: the JDK no longer allows agents to load themselves
    jvmArgs("-XX:+EnableDynamicAgentLoading", "-Xshare:off")
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    finalizedBy(tasks.named("jacocoTestReport"))
}

tasks.named<JacocoReport>("jacocoTestReport") {
    reports {
        xml.required = true
        html.required = true
    }
}
