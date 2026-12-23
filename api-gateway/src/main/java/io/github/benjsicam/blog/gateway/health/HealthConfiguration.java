package io.github.benjsicam.blog.gateway.health;

import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc.MailerServiceBlockingStub;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The health of the backends, named users, posts, comments and mailer: the readiness group (/readyz) includes them
 * (see application.yaml), while liveness (/healthz) only says that the gateway is up.
 */
@Configuration(proxyBeanMethods = false)
public class HealthConfiguration {

    @Bean
    BackendHealthIndicator usersHealthIndicator(UsersServiceBlockingStub usersService) {
        return new BackendHealthIndicator("users", usersService.getChannel());
    }

    @Bean
    BackendHealthIndicator postsHealthIndicator(PostsServiceBlockingStub postsService) {
        return new BackendHealthIndicator("posts", postsService.getChannel());
    }

    @Bean
    BackendHealthIndicator commentsHealthIndicator(CommentsServiceBlockingStub commentsService) {
        return new BackendHealthIndicator("comments", commentsService.getChannel());
    }

    @Bean
    BackendHealthIndicator mailerHealthIndicator(MailerServiceBlockingStub mailerService) {
        return new BackendHealthIndicator("mailer", mailerService.getChannel());
    }
}
