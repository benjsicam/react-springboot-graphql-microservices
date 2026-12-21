package io.github.benjsicam.blog.mailer;

import java.util.regex.Pattern;

/**
 * Takes email addresses out of what is logged and traced: SMTP servers quote the recipient in their replies ("550
 * 5.1.1 &lt;jane@example.com&gt;: Recipient address rejected"), and JavaMail adds the replies and the addresses to its
 * exceptions.
 */
public final class AddressRedaction {

    /**
     * What looks like an email address: a local part (quoted, or with any character an address may have unquoted,
     * apostrophes included), then a domain. The same pattern as in the other implementations of the blog.
     */
    private static final Pattern EMAIL_ADDRESS = Pattern.compile(
            "(?:\"[^\"\\r\\n]*\"|[^\\s<>\"@,;:()\\[\\]]+)@[^\\s<>\"'@,;:()\\[\\]]+");

    private static final String REDACTED = "[address]";

    private AddressRedaction() {
    }

    /** A text with neither the recipient, however it is written, nor anything else that looks like an address. */
    public static String redact(String text, String to) {
        if (text == null) {
            return null;
        }
        String withoutRecipient = to == null || to.isEmpty() ? text : text.replace(to, REDACTED);
        return EMAIL_ADDRESS.matcher(withoutRecipient).replaceAll(REDACTED);
    }

    /**
     * A failure to send a mail, without the addresses in it: the message of each exception in the chain, redacted,
     * and none of the exceptions themselves, whose fields (such as JavaMail's invalid addresses) may hold some.
     */
    public static MailNotSentException redactedFailure(Exception failure, String to) {
        StringBuilder message = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (!message.isEmpty()) {
                message.append("; caused by ");
            }
            message.append(cause.getClass().getName()).append(": ").append(redact(cause.getMessage(), to));
        }
        return new MailNotSentException(message.toString(), failure.getClass().getSimpleName());
    }

    /** A mail that could not be sent. Its message names no address. */
    public static class MailNotSentException extends RuntimeException {

        private final String errorType;

        public MailNotSentException(String message, String errorType) {
            super(message);
            this.errorType = errorType;
        }

        /** The type of the failure, for the span: the class name of the exception that JavaMail threw. */
        public String getErrorType() {
            return errorType;
        }
    }
}
