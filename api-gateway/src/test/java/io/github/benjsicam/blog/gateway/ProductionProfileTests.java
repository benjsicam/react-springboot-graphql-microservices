package io.github.benjsicam.blog.gateway;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import io.github.benjsicam.blog.gateway.testing.GatewayClient;
import io.github.benjsicam.blog.gateway.testing.GatewayIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** The gateway as it runs in production (SPRING_PROFILES_ACTIVE=production). */
@ActiveProfiles("production")
class ProductionProfileTests extends GatewayIntegrationTest {

    @Test
    void graphiqlIsOff() {
        HttpResponse<String> graphiql = client.send(HttpRequest.newBuilder(client.uri().resolve("/graphiql")).build());

        assertThat(graphiql.statusCode()).isEqualTo(404);
    }

    @Test
    void introspectionIsOff() {
        GatewayClient.Response response = client.execute("{ __schema { types { name } } }");

        assertThat(response.errors()).isNotEmpty();
        assertThat(response.data("__schema").isMissingNode() || response.data("__schema").isNull()).isTrue();
    }

    @Test
    void authCookiesAreSecure() {
        signup("Alice", "alice@example.com");

        GatewayClient.Response login = login(client, "alice@example.com", PASSWORD);

        assertThat(login.setCookies()).hasSize(2)
                .allSatisfy(cookie -> assertThat(cookie).contains("Secure").contains("HttpOnly"));
    }
}
