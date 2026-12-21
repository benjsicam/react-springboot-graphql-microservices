package io.github.benjsicam.blog.mailer;

import java.util.Map;
import java.util.function.Function;

/**
 * A mail the service sends.
 *
 * @param name the template's name, and its HTML: templates/mail/{name}.html
 * @param subject the mail's subject
 * @param fields every field the template reads, all required: nothing else reaches the template
 * @param text the plain text alternative of the HTML, from a checked context: for mail clients that show no HTML, and
 *        for spam filters, which distrust HTML-only mail
 */
public record MailTemplate(String name, String subject, Map<String, FieldType> fields,
        Function<Map<String, Object>, String> text) {
}
