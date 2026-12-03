package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;

import com.eventshare.config.ProductionConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProductionConfigTest {
    @Test
    void productionStartupNamesMissingSettingsWithoutEchoingValues() {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .withUserConfiguration(ProductionConfig.class)
                .withPropertyValues("RENDER=true", "app.photo.storage=cloudinary",
                        "app.photo.cloudinary.api-key=private-test-key")
                .run(context -> assertThat(context.getStartupFailure())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContainingAll("DATABASE_URL", "DATABASE_USERNAME", "DATABASE_PASSWORD",
                                "JWT_SECRET", "CLIENT_ORIGIN", "PUBLIC_APP_URL", "CLOUDINARY_CLOUD_NAME",
                                "CLOUDINARY_API_SECRET", "TRUSTED_PROXY_CIDRS")
                        .hasMessageNotContaining("private-test-key"));
    }
}
