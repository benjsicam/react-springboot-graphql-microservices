package io.github.benjsicam.blog.mailer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import com.google.protobuf.ByteString;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc;
import io.github.benjsicam.blog.proto.mailer.SendMailInput;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Mails sent to Mailpit, an SMTP server that keeps what it receives and shows it over HTTP. */
@SpringBootTest(properties = {"spring.grpc.server.port=0", "blog.mail.from=\"GraphQL Blog\" <no-reply@blog.test>"})
@Import(MailerGrpcServiceTests.Mailpit.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MailerGrpcServiceTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class Mailpit {

        @Bean
        GenericContainer<?> mailpit() {
            return new GenericContainer<>("axllent/mailpit:v1.35").withExposedPorts(1025, 8025);
        }

        @Bean
        DynamicPropertyRegistrar smtpServer(GenericContainer<?> mailpit) {
            return registry -> {
                registry.add("blog.mail.smtp-host", mailpit::getHost);
                registry.add("blog.mail.smtp-port", () -> mailpit.getMappedPort(1025));
            };
        }
    }

    @LocalGrpcServerPort
    int port;

    @Autowired
    GenericContainer<?> mailpit;

    @Autowired
    JsonMapper json;

    ManagedChannel channel;

    MailerServiceGrpc.MailerServiceBlockingStub mailer;

    @BeforeAll
    void connect() {
        channel = ManagedChannelBuilder.forAddress("localhost", port).usePlaintext().build();
        mailer = MailerServiceGrpc.newBlockingStub(channel);
    }

    @AfterAll
    void disconnect() {
        channel.shutdownNow();
    }

    @Test
    void rendersAndSendsATemplateWithItsTextAlternative() throws Exception {
        boolean sent = mailer.send(mail("password-reset", "ada@example.com",
                "{\"name\":\"Ada <b>\",\"resetUrl\":\"https://blog.test/reset?token=t\",\"expiresInMinutes\":30,"
                        + "\"basedir\":\"/etc\"}")).getIsSent();

        assertThat(sent).isTrue();
        JsonNode summary = mailpit("/api/v1/message/latest");
        assertThat(summary.path("Subject").asString()).isEqualTo("Reset your password");
        assertThat(summary.path("To").get(0).path("Address").asString()).isEqualTo("ada@example.com");
        assertThat(summary.path("From").path("Address").asString()).isEqualTo("no-reply@blog.test");
        assertThat(text(summary))
                .startsWith("Hi Ada <b>,\n\nSomeone asked to reset the password")
                .contains("https://blog.test/reset?token=t")
                .contains("for 30 minutes");
        assertThat(html(summary))
                .contains("Hi Ada &lt;b&gt;,")
                .contains("href=\"https://blog.test/reset?token=t\"")
                .contains("This is an automatic message from GraphQL Blog.");
    }

    @Test
    void quotesTheCommentOfANewCommentMail() throws Exception {
        mailer.send(mail("new-comment", "ada@example.com", "{\"postAuthor\":\"Ada\",\"commentAuthor\":\"Grace\","
                + "\"comment\":\"Nice!\\nReally.\",\"post\":\"Hello\"}"));

        JsonNode summary = mailpit("/api/v1/message/latest");
        assertThat(text(summary))
                .isEqualTo("Hi Ada,\n\nGrace commented on your post \"Hello\":\n\n> Nice!\n> Really.\n");
        assertThat(html(summary)).contains("<blockquote>Nice!\nReally.</blockquote>");
    }

    @Test
    void refusesWhatItCannotSend() {
        assertRefused("Unknown template.", mail("../../etc/passwd", "ada@example.com", "{}"));
        assertRefused("The recipient must be one email address.",
                mail("welcome", "ada@example.com,grace@example.com", "{\"name\":\"Ada\"}"));
        assertRefused("The template data is not JSON.", mail("welcome", "ada@example.com", "{name"));
        assertRefused("The template data must be a JSON object.", mail("welcome", "ada@example.com", "[]"));
        assertRefused("The template data has no valid name.", mail("welcome", "ada@example.com", "{\"name\":\" \"}"));
        assertRefused("The template data has no valid resetUrl.", mail("password-reset", "ada@example.com",
                "{\"name\":\"Ada\",\"resetUrl\":\"javascript:alert(1)\",\"expiresInMinutes\":30}"));
    }

    private void assertRefused(String message, SendMailInput input) {
        StatusRuntimeException failure = assertThrows(StatusRuntimeException.class, () -> mailer.send(input));
        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(failure.getStatus().getDescription()).isEqualTo(message);
    }

    /** The text of a mail, with the line breaks it was written with: SMTP sends CRLF. */
    private static String text(JsonNode summary) {
        return summary.path("Text").asString().replace("\r\n", "\n");
    }

    private static String html(JsonNode summary) {
        return summary.path("HTML").asString().replace("\r\n", "\n");
    }

    private static SendMailInput mail(String template, String to, String data) {
        return SendMailInput.newBuilder().setTemplate(template).setTo(to)
                .setData(ByteString.copyFrom(data, StandardCharsets.UTF_8)).build();
    }

    private JsonNode mailpit(String path) throws Exception {
        URI uri = URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + path);
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
        return json.readTree(response.body());
    }
}
