package io.github.benjsicam.blog.mailer;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The SMTP connection, and the sender of every mail. SMTP_SECURE=true is TLS from the start (port 465 by default);
 * otherwise the connection is upgraded with STARTTLS when the server offers it (port 587 by default). Without
 * SMTP_USER, no login is attempted, as with a local relay or Mailpit.
 *
 * @param smtpHost (SMTP_HOST)
 * @param smtpPort (SMTP_PORT), or 0 for the default of smtpSecure
 * @param smtpSecure (SMTP_SECURE)
 * @param smtpUser (SMTP_USER)
 * @param smtpPassword (SMTP_PASS)
 * @param from the sender (MAIL_FROM)
 */
@ConfigurationProperties("blog.mail")
public record MailerProperties(String smtpHost, int smtpPort, boolean smtpSecure, String smtpUser,
        String smtpPassword, String from) {

    public static final String DEFAULT_FROM = "\"GraphQL Blog\" <no-reply@localhost>";

    public MailerProperties {
        smtpHost = smtpHost == null || smtpHost.isBlank() ? "localhost" : smtpHost;
        if (smtpPort == 0) {
            smtpPort = smtpSecure ? 465 : 587;
        }
        // A typo must stop the service at startup, rather than send to another port than the one configured
        if (smtpPort < 1 || smtpPort > 65535) {
            throw new IllegalArgumentException("SMTP_PORT must be a port number, not " + smtpPort);
        }
        from = from == null || from.isBlank() ? DEFAULT_FROM : from;
    }
}
