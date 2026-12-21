// The users: accounts, their names and emails, and their password hashes, over gRPC.
plugins {
    id("blog.service-conventions")
}

dependencies {
    implementation(project(":libs:data-commons"))

    testImplementation(testFixtures(project(":libs:data-commons")))
}
