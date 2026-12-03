package com.eventshare.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AlbumEmailConfig {
    @Bean
    JavaMailSenderImpl albumMailSender(@Value("${SMTP_HOST:}") String host,
                                       @Value("${SMTP_PORT:587}") String port,
                                       @Value("${SMTP_USERNAME:}") String username,
                                       @Value("${SMTP_PASSWORD:}") String password) {
        var sender = new JavaMailSenderImpl();
        sender.setHost(host.strip());
        sender.setUsername(username.strip());
        sender.setPassword(password.strip());
        try {
            int smtpPort = Integer.parseInt(port.strip());
            if (smtpPort < 1 || smtpPort > 65535) throw new NumberFormatException();
            sender.setPort(smtpPort);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("SMTP_PORT must be a TCP port from 1 to 65535");
        }

        var properties = sender.getJavaMailProperties();
        properties.setProperty("mail.smtp.auth", "true");
        properties.setProperty("mail.smtp.starttls.enable", "true");
        properties.setProperty("mail.smtp.starttls.required", "true");
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        properties.setProperty("mail.smtp.connectiontimeout", "5000");
        properties.setProperty("mail.smtp.timeout", "10000");
        properties.setProperty("mail.smtp.writetimeout", "10000");
        properties.setProperty("mail.debug", "false");
        return sender;
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskExecutor albumExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("album-email-");
        return executor;
    }
}
