// The gRPC contracts between the gateway and the microservices: the .proto files in src/main/proto, compiled into
// Java messages and stubs at build time.
plugins {
    id("blog.library-conventions")
    alias(libs.plugins.protobuf)
}

dependencies {
    api("io.grpc:grpc-protobuf")
    api("io.grpc:grpc-stub")
    api("com.google.protobuf:protobuf-java")
    api("com.google.protobuf:protobuf-java-util")
    // The generated stubs are annotated with javax.annotation.Generated
    compileOnly("org.apache.tomcat:annotations-api:6.0.53")
}

protobuf {
    protoc {
        artifact = libs.protobuf.compiler.get().toString()
    }
    plugins {
        create("grpc") {
            artifact = libs.grpc.compiler.get().toString()
        }
    }
    generateProtoTasks {
        all().configureEach {
            plugins {
                create("grpc")
            }
        }
    }
}
