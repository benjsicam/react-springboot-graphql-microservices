package io.github.benjsicam.blog.gateway.auth;

import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.benjsicam.blog.gateway.testing.FakeBackend.SentMail;
import io.github.benjsicam.blog.gateway.testing.GatewayClient;
import io.github.benjsicam.blog.gateway.testing.GatewayIntegrationTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class AuthIntegrationTests extends GatewayIntegrationTest {

    private static final String ME = "{ me { id name email } }";

    @Test
    void signupWelcomesTheUserWhoCanThenLogIn() {
        String id = signup("Alice", "alice@example.com");

        await().atMost(Duration.ofSeconds(5)).until(() -> !BACKEND.mails.isEmpty());
        SentMail welcome = BACKEND.mails.get(0);
        assertThat(welcome.template()).isEqualTo("welcome");
        assertThat(welcome.to()).isEqualTo("alice@example.com");
        assertThat(welcome.data()).contains("\"name\":\"Alice\"");

        GatewayClient.Response login = login(client, "alice@example.com", PASSWORD);
        assertThat(login.errors()).isEmpty();
        assertThat(login.data("login.user.id").asString()).isEqualTo(id);
        assertThat(login.data("login.user.email").asString()).isEqualTo("alice@example.com");
        assertThat(login.setCookies())
                .anySatisfy(cookie -> assertThat(cookie).startsWith("access-token=").contains("HttpOnly")
                        .contains("SameSite=Strict").contains("Path=/").doesNotContain("Secure"))
                .anySatisfy(cookie -> assertThat(cookie).startsWith("refresh-token=").contains("HttpOnly"));

        GatewayClient.Response me = client.execute(ME);
        assertThat(me.data("me.name").asString()).isEqualTo("Alice");
        assertThat(me.data("me.email").asString()).isEqualTo("alice@example.com");
    }

    @Test
    void signupRefusesATakenEmail() {
        signup("Alice", "alice@example.com");

        GatewayClient.Response again = client.execute("""
                mutation { signup(data: {name: "Other", email: "alice@example.com", password: "another password"}) {
                  user { id } } }""");

        assertThat(again.errorMessage()).isEqualTo("Email taken");
        assertThat(again.errorCode()).isEqualTo("BAD_USER_INPUT");
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() {
        signup("Alice", "alice@example.com");

        GatewayClient.Response wrongPassword = login(client, "alice@example.com", "not the password");
        GatewayClient.Response unknownEmail = login(client, "nobody@example.com", PASSWORD);

        assertThat(wrongPassword.errorMessage()).isEqualTo("Unable to login");
        assertThat(wrongPassword.errorCode()).isEqualTo("BAD_USER_INPUT");
        assertThat(unknownEmail.errorMessage()).isEqualTo(wrongPassword.errorMessage());
        assertThat(wrongPassword.setCookies()).isEmpty();
    }

    @Test
    void repeatedLoginFailuresAreRateLimited() {
        signup("Alice", "alice@example.com");
        for (int attempt = 0; attempt < RateLimit.LOGIN_FAILURES_PER_ACCOUNT_AND_IP.limit(); attempt++) {
            assertThat(login(client, "alice@example.com", "not the password").errorMessage())
                    .isEqualTo("Unable to login");
        }

        GatewayClient.Response limited = login(client, "alice@example.com", PASSWORD);

        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.errorCode()).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(limited.errorMessage()).isEqualTo("Too many attempts. Try again later.");
        assertThat(limited.headers().firstValue("retry-after")).hasValueSatisfying(
                seconds -> assertThat(Integer.parseInt(seconds)).isPositive());
    }

    @Test
    void withoutAnAccessTokenTheViewerIsUnauthenticated() {
        GatewayClient.Response me = client.execute(ME);

        assertThat(me.status()).isEqualTo(200);
        assertThat(me.errorMessage()).isEqualTo("Unauthorized");
        assertThat(me.errorCode()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void aRefreshTokenWorksOnceAndItsReuseRevokesTheSession() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String firstRefreshToken = alice.cookie(AuthCookies.REFRESH_TOKEN_COOKIE);

        GatewayClient.Response refreshed = alice.execute("mutation { refreshToken { user { name email } } }");
        assertThat(refreshed.errors()).isEmpty();
        assertThat(refreshed.data("refreshToken.user.email").asString()).isEqualTo("alice@example.com");
        String secondRefreshToken = alice.cookie(AuthCookies.REFRESH_TOKEN_COOKIE);
        assertThat(secondRefreshToken).isNotEqualTo(firstRefreshToken);

        // A copy of the first token, used again: the session ends for both holders
        GatewayClient thief = newClient();
        thief.setCookie(AuthCookies.REFRESH_TOKEN_COOKIE, firstRefreshToken);
        assertThat(thief.execute("mutation { refreshToken { user { id } } }").errorCode())
                .isEqualTo("UNAUTHENTICATED");
        assertThat(alice.execute("mutation { refreshToken { user { id } } }").errorCode())
                .isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void logoutEndsTheSession() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String refreshToken = alice.cookie(AuthCookies.REFRESH_TOKEN_COOKIE);

        GatewayClient.Response logout = alice.execute("mutation { logout }");

        assertThat(logout.data("logout").asBoolean()).isTrue();
        assertThat(logout.setCookies()).allSatisfy(cookie -> assertThat(cookie).contains("Max-Age=0"));
        assertThat(alice.cookie(AuthCookies.ACCESS_TOKEN_COOKIE)).isNull();
        GatewayClient copy = newClient();
        copy.setCookie(AuthCookies.REFRESH_TOKEN_COOKIE, refreshToken);
        assertThat(copy.execute("mutation { refreshToken { user { id } } }").errorCode())
                .isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void aPasswordResetLinkSetsANewPasswordOnceAndSignsEveryoneOut() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");

        GatewayClient.Response forgot = client.execute(
                "mutation { forgotPassword(data: {email: \"alice@example.com\"}) }");
        assertThat(forgot.data("forgotPassword").asBoolean()).isTrue();
        await().atMost(Duration.ofSeconds(5))
                .until(() -> BACKEND.mails.stream().anyMatch(mail -> mail.template().equals("password-reset")));
        SentMail mail = BACKEND.mails.stream().filter(sent -> sent.template().equals("password-reset")).findFirst()
                .orElseThrow();
        Matcher link = Pattern.compile("http://localhost:8080/reset-password\\?token=([\\w.-]+)").matcher(mail.data());
        assertThat(link.find()).as("reset link in %s", mail.data()).isTrue();
        String token = link.group(1);

        String reset = """
                mutation Reset($data: ResetPasswordInput!) { resetPassword(data: $data) }""";
        Map<String, Object> data = Map.of("data", Map.of(
                "token", token, "newPassword", "a brand new password", "confirmPassword", "a brand new password"));
        assertThat(client.execute(reset, data).data("resetPassword").asBoolean()).isTrue();

        assertThat(alice.execute(ME).errorCode()).isEqualTo("UNAUTHENTICATED");
        assertThat(login(newClient(), "alice@example.com", PASSWORD).errorMessage()).isEqualTo("Unable to login");
        assertThat(login(newClient(), "alice@example.com", "a brand new password").errors()).isEmpty();
        assertThat(client.execute(reset, data).errorMessage())
                .isEqualTo("This password reset link is invalid or has expired.");
    }

    @Test
    void forgotPasswordAnswersTheSameForAnUnknownEmail() {
        GatewayClient.Response forgot = client.execute(
                "mutation { forgotPassword(data: {email: \"nobody@example.com\"}) }");

        assertThat(forgot.data("forgotPassword").asBoolean()).isTrue();
        assertThat(BACKEND.mails).isEmpty();
    }
}
