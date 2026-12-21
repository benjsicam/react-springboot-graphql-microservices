package io.github.benjsicam.blog.mailer;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc;
import io.github.benjsicam.blog.proto.mailer.SendMailInput;
import io.github.benjsicam.blog.proto.mailer.SendMailPayload;
import io.grpc.stub.StreamObserver;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.grpc.server.service.GrpcService;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders a template with its data (JSON) and sends it to one address. Neither the address nor the data is logged:
 * they are personal, and the data can hold a password reset link. Rendering and sending is a span of its own ("smtp
 * send"), with the template's name, which shows how long the SMTP server takes, apart from the call.
 */
@GrpcService
public class MailerGrpcService extends MailerServiceGrpc.MailerServiceImplBase {

    static final String DATA_NOT_JSON = "The template data is not JSON.";

    static final String DATA_NOT_OBJECT = "The template data must be a JSON object.";

    static final String INVALID_FIELD = "The template data has no valid %s.";

    static final String INVALID_RECIPIENT = "The recipient must be one email address.";

    static final String UNKNOWN_TEMPLATE = "Unknown template.";

    private final JavaMailSender mailSender;

    private final ITemplateEngine templates;

    private final JsonMapper json;

    private final ObservationRegistry observations;

    private final MailerProperties properties;

    public MailerGrpcService(JavaMailSender mailSender, ITemplateEngine templates, JsonMapper json,
            ObservationRegistry observations, MailerProperties properties) {
        this.mailSender = mailSender;
        this.templates = templates;
        this.json = json;
        this.observations = observations;
        this.properties = properties;
    }

    @Override
    public void send(SendMailInput request, StreamObserver<SendMailPayload> responseObserver) {
        MailTemplate template = MailTemplates.find(request.getTemplate());
        if (template == null) {
            throw ServiceException.invalidArgument(UNKNOWN_TEMPLATE);
        }
        if (!MailTemplates.isSingleAddress(request.getTo())) {
            throw ServiceException.invalidArgument(INVALID_RECIPIENT);
        }
        Map<String, Object> context = context(template, data(request));

        Observation.createNotStarted("smtp send", observations)
                .lowCardinalityKeyValue("app.mail.template", template.name())
                .observe(() -> send(template, request.getTo(), context));

        responseObserver.onNext(SendMailPayload.newBuilder().setIsSent(true).build());
        responseObserver.onCompleted();
    }

    private void send(MailTemplate template, String to, Map<String, Object> context) {
        Context variables = new Context();
        variables.setVariables(context);
        variables.setVariable("subject", template.subject());
        String html = templates.process("mail/" + template.name(), variables);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.from());
            helper.setTo(to);
            helper.setSubject(template.subject());
            helper.setText(template.text().apply(context), html);
            mailSender.send(message);
        } catch (MailException | MessagingException exception) {
            // Without the addresses that the mail server quoted, which would reach the logs and the traces
            throw AddressRedaction.redactedFailure(exception, to);
        }
    }

    /** The data of a mail: a JSON object. */
    private JsonNode data(SendMailInput request) {
        JsonNode data;
        try {
            data = json.readTree(request.getData().toString(StandardCharsets.UTF_8));
        } catch (JacksonException exception) {
            throw ServiceException.invalidArgument(DATA_NOT_JSON);
        }
        if (data == null || !data.isObject()) {
            throw ServiceException.invalidArgument(DATA_NOT_OBJECT);
        }
        return data;
    }

    /**
     * The context of a template: its fields, taken from the data, each checked. Fields the template does not declare
     * are dropped. INVALID_ARGUMENT names the first field missing or invalid.
     */
    private Map<String, Object> context(MailTemplate template, JsonNode data) {
        Map<String, Object> context = new LinkedHashMap<>();
        for (Map.Entry<String, FieldType> field : template.fields().entrySet()) {
            JsonNode value = data.get(field.getKey());
            Object converted = value == null ? null : json.treeToValue(value, Object.class);
            if (!field.getValue().isValid(converted)) {
                throw ServiceException.invalidArgument(INVALID_FIELD.formatted(field.getKey()));
            }
            context.put(field.getKey(), converted);
        }
        return context;
    }
}
