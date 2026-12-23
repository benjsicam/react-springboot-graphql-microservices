package io.github.benjsicam.blog.mailer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static java.util.Map.entry;

/**
 * The mails the service sends, by template name. Only these can be sent: the name is never used as a path otherwise.
 * The same subjects and texts as in every implementation of the blog.
 */
public final class MailTemplates {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|\\r|\\n");

    private static final Pattern SINGLE_ADDRESS = Pattern.compile(
            "^[^\\s@,;:<>()\\[\\]\\\\\"]+@[^\\s@,;:<>()\\[\\]\\\\\"]+\\.[^\\s@,;:<>()\\[\\]\\\\\"]+$");

    private static final Map<String, MailTemplate> TEMPLATES = new LinkedHashMap<>();

    static {
        add(new MailTemplate("welcome", "Welcome to GraphQL Blog", fields(entry("name", FieldType.TEXT)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "Welcome to GraphQL Blog! Your account is ready: you can log in with this email address and "
                                + "start writing posts.")));
        add(new MailTemplate("password-changed", "Your password was changed", fields(entry("name", FieldType.TEXT)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "The password of your GraphQL Blog account was just changed, and every device that was "
                                + "logged in has been logged out.",
                        "If you did not make this change, reset your password now from the login page, as someone "
                                + "else may know it.")));
        add(new MailTemplate("password-reset", "Reset your password",
                fields(entry("name", FieldType.TEXT), entry("resetUrl", FieldType.URL),
                        entry("expiresInMinutes", FieldType.MINUTES)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "Someone asked to reset the password of your GraphQL Blog account. If it was you, choose a "
                                + "new password here:",
                        show(context.get("resetUrl")),
                        "The link works once, for " + show(context.get("expiresInMinutes")) + " minutes. If you did "
                                + "not ask for it, ignore this email: your password stays as it is.")));
        add(new MailTemplate("email-changed", "Your email address was changed", fields(entry("name", FieldType.TEXT)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "This address is now the email of your GraphQL Blog account: use it to log in from now on. "
                                + "Every device that was logged in has been logged out.")));
        add(new MailTemplate("email-changed-previous", "Your email address was changed",
                fields(entry("name", FieldType.TEXT)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "The email of your GraphQL Blog account was just changed, so this address is no longer linked "
                                + "to it, and every device that was logged in has been logged out.",
                        "If you did not make this change, contact us right away: someone else may have access to "
                                + "your account.")));
        add(new MailTemplate("profile-updated", "Your profile was updated",
                fields(entry("name", FieldType.TEXT), entry("changes", FieldType.LIST)),
                context -> paragraphs(
                        "Hi " + show(context.get("name")) + ",",
                        "Your GraphQL Blog profile was updated. Changed: " + show(context.get("changes")) + ".",
                        "If you did not make this change, change your password, as someone else may have access to "
                                + "your account.")));
        add(new MailTemplate("new-comment", "New comment on your post",
                fields(entry("postAuthor", FieldType.TEXT), entry("commentAuthor", FieldType.TEXT),
                        entry("comment", FieldType.TEXT), entry("post", FieldType.TEXT)),
                context -> paragraphs(
                        "Hi " + show(context.get("postAuthor")) + ",",
                        show(context.get("commentAuthor")) + " commented on your post \"" + show(context.get("post"))
                                + "\":",
                        quote(context.get("comment")))));
    }

    private MailTemplates() {
    }

    /** The template of this name, or null when there is none. */
    public static MailTemplate find(String name) {
        return TEMPLATES.get(name);
    }

    /**
     * Whether a recipient is one plain address. A list (commas, semicolons), a display name or a line break would let
     * the caller send the mail to more people, or add headers.
     */
    public static boolean isSingleAddress(String to) {
        return to.length() <= 254 && SINGLE_ADDRESS.matcher(to).matches();
    }

    /**
     * A value of a checked context as one line of text, a list joined with commas: a line break in a name or a title
     * would otherwise start a paragraph of its own, which would read as the mail's own words.
     */
    static String show(Object value) {
        String text = value instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList())
                : String.valueOf(value);
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }

    /** Text quoted on every line, as mail clients quote, so that no line of it reads as the mail's own words. */
    static String quote(Object value) {
        List<String> lines = new ArrayList<>();
        for (String line : LINE_BREAK.split(String.valueOf(value), -1)) {
            lines.add(line.isEmpty() ? ">" : "> " + line);
        }
        return String.join("\n", lines);
    }

    /** Paragraphs of plain text, separated by a blank line. */
    private static String paragraphs(String... lines) {
        return String.join("\n\n", lines) + "\n";
    }

    /** A template's fields, in the order they are checked. */
    @SafeVarargs
    private static Map<String, FieldType> fields(Map.Entry<String, FieldType>... entries) {
        Map<String, FieldType> fields = new LinkedHashMap<>();
        for (Map.Entry<String, FieldType> entry : entries) {
            fields.put(entry.getKey(), entry.getValue());
        }
        return fields;
    }

    private static void add(MailTemplate template) {
        TEMPLATES.put(template.name(), template);
    }
}
