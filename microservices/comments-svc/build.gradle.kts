// The comments on posts, and whether their post is a draft, over gRPC.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:data-commons"))

    testImplementation(testFixtures(project(":libs:data-commons")))
}
