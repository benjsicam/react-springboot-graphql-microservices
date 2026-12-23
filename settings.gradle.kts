// The Java side of the blog: the shared libraries, the gRPC microservices and the GraphQL API gateway. The web app
// (web-app/) is built with npm, apart from Gradle.
pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "react-springboot-graphql-microservices"

include(
    "libs:proto",
    "libs:grpc-commons",
    "libs:data-commons",
    "microservices:users-svc",
    "microservices:posts-svc",
    "microservices:comments-svc",
    "microservices:search-svc",
    "microservices:mailer-svc",
    "api-gateway",
)
