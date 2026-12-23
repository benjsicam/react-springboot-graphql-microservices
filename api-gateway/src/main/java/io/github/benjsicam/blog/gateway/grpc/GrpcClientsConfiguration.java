package io.github.benjsicam.blog.gateway.grpc;

import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc.MailerServiceBlockingStub;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc.SearchServiceBlockingStub;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.grpc.client.GrpcChannelFactory;

/**
 * The clients of the microservices. Each one's address, and the deadline of its calls, come from
 * {@code spring.grpc.client.channel.<name>} (USERS_SVC_URL, ..., and GRPC_TIMEOUT_MS): a microservice that hangs fails
 * the request with DEADLINE_EXCEEDED instead of keeping it open. Every call carries the request's id, and its trace.
 */
@Configuration(proxyBeanMethods = false)
public class GrpcClientsConfiguration {

    @Bean
    @GlobalClientInterceptor
    RequestIdClientInterceptor requestIdClientInterceptor() {
        return new RequestIdClientInterceptor();
    }

    @Bean
    UsersServiceBlockingStub usersService(GrpcChannelFactory channels) {
        return UsersServiceGrpc.newBlockingStub(channels.createChannel("users"));
    }

    @Bean
    PostsServiceBlockingStub postsService(GrpcChannelFactory channels) {
        return PostsServiceGrpc.newBlockingStub(channels.createChannel("posts"));
    }

    @Bean
    CommentsServiceBlockingStub commentsService(GrpcChannelFactory channels) {
        return CommentsServiceGrpc.newBlockingStub(channels.createChannel("comments"));
    }

    @Bean
    MailerServiceBlockingStub mailerService(GrpcChannelFactory channels) {
        return MailerServiceGrpc.newBlockingStub(channels.createChannel("mailer"));
    }

    @Bean
    SearchServiceBlockingStub searchService(GrpcChannelFactory channels) {
        return SearchServiceGrpc.newBlockingStub(channels.createChannel("search"));
    }
}
