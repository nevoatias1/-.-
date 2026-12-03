package com.eventshare.config;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
public class ProductionConfig {
    @Bean
    static BeanFactoryPostProcessor validateProductionSettings(Environment env) {
        return factory -> {
            List<String> missing = new ArrayList<>();
            require(env, missing, "spring.datasource.url", "DATABASE_URL");
            require(env, missing, "spring.datasource.username", "DATABASE_USERNAME");
            require(env, missing, "spring.datasource.password", "DATABASE_PASSWORD");
            require(env, missing, "app.jwt.secret", "JWT_SECRET");
            require(env, missing, "app.client-origin", "CLIENT_ORIGIN");
            require(env, missing, "app.public-url", "PUBLIC_APP_URL");
            if ("cloudinary".equals(env.getProperty("app.photo.storage"))) {
                require(env, missing, "app.photo.cloudinary.cloud-name", "CLOUDINARY_CLOUD_NAME");
                require(env, missing, "app.photo.cloudinary.api-key", "CLOUDINARY_API_KEY");
                require(env, missing, "app.photo.cloudinary.api-secret", "CLOUDINARY_API_SECRET");
            }
            if (env.getProperty("RENDER", Boolean.class, false)) {
                require(env, missing, "app.trusted-proxy-regex", "TRUSTED_PROXY_REGEX");
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Missing production settings: " + String.join(", ", missing));
            }
            if (env.getRequiredProperty("app.jwt.secret").getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalStateException("JWT_SECRET must contain at least 32 UTF-8 bytes");
            }
            requireHttpsOrigin(env.getRequiredProperty("app.client-origin"), "CLIENT_ORIGIN");
            requireHttpsOrigin(env.getRequiredProperty("app.public-url"), "PUBLIC_APP_URL");
            if (!env.getRequiredProperty("app.client-origin").equals(env.getRequiredProperty("app.public-url"))) {
                throw new IllegalStateException("CLIENT_ORIGIN and PUBLIC_APP_URL must match in production");
            }
        };
    }

    private static void require(Environment env, List<String> missing, String property, String variable) {
        if (env.getProperty(property, "").isBlank()) missing.add(variable);
    }

    private static void requireHttpsOrigin(String value, String variable) {
        try {
            URI uri = URI.create(value);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && uri.getPort() <= 65535) return;
        } catch (IllegalArgumentException ignored) {
            // Report the variable name without echoing its value.
        }
        throw new IllegalStateException(variable + " must be an HTTPS origin without a path or trailing slash");
    }
}
