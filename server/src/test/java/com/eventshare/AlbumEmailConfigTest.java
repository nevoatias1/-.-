package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;

import com.eventshare.config.AlbumEmailConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class AlbumEmailConfigTest {
    @Test
    void trimsSmtpEnvironmentValuesAndRequiresStartTls() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                .withUserConfiguration(AlbumEmailConfig.class)
                .withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("smtp-test", Map.of(
                                "SMTP_HOST", "  smtp.gmail.com  ",
                                "SMTP_PORT", " 587 ",
                                "SMTP_USERNAME", " sender@example.test ",
                                "SMTP_PASSWORD", " test password ",
                                "spring.mail.host", "ignored.example.test",
                                "spring.mail.properties.mail.smtp.starttls.required", "false"))))
                .run(context -> {
                    assertThat(context).hasSingleBean(JavaMailSenderImpl.class);
                    var sender = context.getBean(JavaMailSenderImpl.class);
                    assertThat(sender.getHost()).isEqualTo("smtp.gmail.com");
                    assertThat(sender.getPort()).isEqualTo(587);
                    assertThat(sender.getUsername()).isEqualTo("sender@example.test");
                    assertThat(sender.getPassword()).isEqualTo("test password");
                    assertThat(sender.getJavaMailProperties())
                            .containsEntry("mail.smtp.auth", "true")
                            .containsEntry("mail.smtp.starttls.enable", "true")
                            .containsEntry("mail.smtp.starttls.required", "true")
                            .containsEntry("mail.smtp.ssl.checkserveridentity", "true")
                            .containsEntry("mail.smtp.connectiontimeout", "5000")
                            .containsEntry("mail.smtp.timeout", "10000")
                            .containsEntry("mail.smtp.writetimeout", "10000")
                            .containsEntry("mail.debug", "false");
                });
    }
}
