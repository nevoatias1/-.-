package com.eventshare.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.boot.web.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

@Configuration
public class PhotoMultipartConfig {
    @Bean
    MultipartConfigElement multipartConfigElement(MultipartProperties properties) {
        long fileBytes = properties.getMaxFileSize().toBytes();
        long overhead = DataSize.ofKilobytes(64).toBytes();
        if (fileBytes <= 0 || fileBytes > Long.MAX_VALUE - overhead) {
            throw new IllegalStateException("PHOTO_MAX_FILE_SIZE must be a positive size");
        }
        var factory = new MultipartConfigFactory();
        factory.setMaxFileSize(properties.getMaxFileSize());
        factory.setMaxRequestSize(DataSize.ofBytes(fileBytes + overhead));
        return factory.createMultipartConfig();
    }
}
