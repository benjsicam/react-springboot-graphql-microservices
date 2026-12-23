// The posts: titles, bodies, whether they are published, and who wrote them, over gRPC.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:data-commons"))

    testImplementation(testFixtures(project(":libs:data-commons")))
}
