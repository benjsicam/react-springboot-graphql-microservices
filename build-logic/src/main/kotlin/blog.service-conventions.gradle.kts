// A deployable Spring Boot application: an executable jar whose layers the Dockerfiles extract.
plugins {
    id("blog.java-conventions")
    id("org.springframework.boot")
}

springBoot {
    // build-info.properties: the version and build time that /actuator/info and the logs report
    buildInfo()
}

tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    archiveFileName = "app.jar"
}

tasks.named<Jar>("jar") {
    enabled = false
}
