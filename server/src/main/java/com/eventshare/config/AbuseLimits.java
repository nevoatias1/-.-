package com.eventshare.config;

import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.abuse")
public record AbuseLimits(@Positive int loginIpLimit, @Positive int loginEmailLimit, Duration loginWindow,
                          @Positive int registrationLimit, Duration registrationWindow,
                          @Positive int uploadLimit, Duration uploadWindow,
                          @Positive int eventGuestCap, @Positive int eventPhotoCap) {}
