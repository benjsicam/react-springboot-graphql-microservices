package io.github.benjsicam.blog.gateway.mailer;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.google.protobuf.ByteString;
import io.github.benjsicam.blog.gateway.config.BackgroundTasks;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc.MailerServiceBlockingStub;
import io.github.benjsicam.blog.proto.mailer.SendMailInput;
import io.grpc.StatusRuntimeException;
import tools.jackson.databind.json.JsonMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends mails through mailer-svc, without holding up or failing what the user did: a mail that cannot be sent (the
 * mailer or the SMTP server is down, slow or refuses it) is logged, and the user's action stands. Neither the address
 * nor the data is logged: they are personal, and a password reset link in the data would let anyone reading the logs
 * take over the account.
 */
@Component
public class Mailer {

    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    /** The mails the gateway sends: mailer-svc's templates. */
    public enum Template {
        WELCOME("welcome"),
        PASSWORD_CHANGED("password-changed"),
        PASSWORD_RESET("password-reset"),
        EMAIL_CHANGED("email-changed"),
        EMAIL_CHANGED_PREVIOUS("email-changed-previous"),
        PROFILE_UPDATED("profile-updated");

        private final String id;

        Template(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    private final MailerServiceBlockingStub mailerService;

    private final JsonMapper jsonMapper;

    private final BackgroundTasks backgroundTasks;

    public Mailer(MailerServiceBlockingStub mailerService, JsonMapper jsonMapper, BackgroundTasks backgroundTasks) {
        this.mailerService = mailerService;
        this.jsonMapper = jsonMapper;
        this.backgroundTasks = backgroundTasks;
    }

    /**
     * Starts sending a mail and returns at once. The future it returns, which callers need not wait for, completes
     * once the mail is sent or the failure logged; it never fails.
     */
    public CompletableFuture<Void> send(Template template, String to, Map<String, Object> data) {
        return backgroundTasks.run("Mail not sent", () -> sendNow(template, to, data));
    }

    /** Sends a mail, and logs whether it was sent. */
    public void sendNow(Template template, String to, Map<String, Object> data) {
        try {
            mailerService.send(SendMailInput.newBuilder()
                    .setTemplate(template.id())
                    .setTo(to)
                    .setData(ByteString.copyFrom(jsonMapper.writeValueAsBytes(data)))
                    .build());
            log.atInfo().addKeyValue("template", template.id()).log("Mail sent");
        } catch (StatusRuntimeException e) {
            log.atError()
                    .addKeyValue("template", template.id())
                    .addKeyValue("code", e.getStatus().getCode().name())
                    .log("Mail not sent: {}", e.getStatus().getDescription());
        }
    }
}
