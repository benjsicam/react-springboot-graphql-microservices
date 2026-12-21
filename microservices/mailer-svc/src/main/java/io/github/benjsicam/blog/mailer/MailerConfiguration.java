package io.github.benjsicam.blog.mailer;

import java.util.Properties;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration(proxyBeanMethods = false)
public class MailerConfiguration {

    /** How long the SMTP server may take to accept a connection, and to answer each command. */
    private static final String TIMEOUT_MILLIS = "10000";

    @Bean
    JavaMailSenderImpl mailSender(MailerProperties properties) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(properties.smtpHost());
        sender.setPort(properties.smtpPort());
        sender.setDefaultEncoding("UTF-8");

        Properties javaMail = new Properties();
        javaMail.put("mail.transport.protocol", properties.smtpSecure() ? "smtps" : "smtp");
        javaMail.put("mail.smtp.starttls.enable", "true");
        javaMail.put("mail.smtp.connectiontimeout", TIMEOUT_MILLIS);
        javaMail.put("mail.smtp.timeout", TIMEOUT_MILLIS);
        javaMail.put("mail.smtp.writetimeout", TIMEOUT_MILLIS);
        javaMail.put("mail.smtps.connectiontimeout", TIMEOUT_MILLIS);
        javaMail.put("mail.smtps.timeout", TIMEOUT_MILLIS);
        javaMail.put("mail.smtps.writetimeout", TIMEOUT_MILLIS);
        if (properties.smtpUser() != null && !properties.smtpUser().isEmpty()) {
            sender.setUsername(properties.smtpUser());
            sender.setPassword(properties.smtpPassword());
            javaMail.put("mail.smtp.auth", "true");
            javaMail.put("mail.smtps.auth", "true");
        }
        sender.setJavaMailProperties(javaMail);
        return sender;
    }
}
