package io.github.benjsicam.blog.gateway.graphql;

import graphql.schema.GraphQLObjectType;
import graphql.schema.TypeResolver;
import io.github.benjsicam.blog.gateway.comments.CommentModel;
import io.github.benjsicam.blog.gateway.posts.PostModel;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlHttpHandler;

/**
 * The GraphQL API: the schema is src/main/resources/graphql/schema.graphqls, the same as the other implementations of
 * the blog, and its resolvers are the controllers of each package. Here are its scalars, the type of a search result,
 * the errors clients see, and the limits of an operation.
 */
@Configuration(proxyBeanMethods = false)
public class GraphQlConfiguration {

    @Bean
    RuntimeWiringConfigurer runtimeWiringConfigurer() {
        return wiring -> wiring
                .scalar(Scalars.DATE_TIME)
                .scalar(Scalars.EMAIL_ADDRESS)
                .scalar(Scalars.UNSIGNED_INT)
                .type("SearchResult", type -> type.typeResolver(searchResultType()));
    }

    /** A search result is a post, a comment or a user. */
    private static TypeResolver searchResultType() {
        return environment -> {
            Object node = environment.getObject();
            String name;
            if (node instanceof PostModel) {
                name = "Post";
            } else if (node instanceof CommentModel) {
                name = "Comment";
            } else {
                name = "User";
            }
            return (GraphQLObjectType) environment.getSchema().getType(name);
        };
    }

    @Bean
    ApiExceptionResolver apiExceptionResolver() {
        return new ApiExceptionResolver();
    }

    @Bean
    OperationLimits operationLimits() {
        return new OperationLimits();
    }

    @Bean
    GraphQlHttpHandler graphQlHttpHandler(WebGraphQlHandler webGraphQlHandler) {
        return new RateLimitedStatusHttpHandler(webGraphQlHandler);
    }
}
