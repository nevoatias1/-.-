package com.eventshare.config;

import java.io.IOException;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
public class SpaConfig implements WebMvcConfigurer {
    @Bean
    RouterFunction<ServerResponse> spaHome() {
        var index = new ClassPathResource("static/index.html");
        // Handle "/" before Boot's welcome page forward so it uses the same cache policy.
        return RouterFunctions.route().GET("/", request -> index.exists()
                ? ServerResponse.ok().contentType(MediaType.TEXT_HTML).cacheControl(CacheControl.noStore()).body(index)
                : ServerResponse.notFound().build()).build();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noStore())
                .resourceChain(false)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String path, Resource location) throws IOException {
                        if (path.equals("api") || path.startsWith("api/")) return null;
                        if (path.isEmpty() || path.equals("/")) return super.getResource("index.html", location);
                        Resource file = super.getResource(path, location);
                        if (file != null) return file;
                        String lastSegment = path.substring(path.lastIndexOf('/') + 1);
                        return lastSegment.contains(".") ? null : super.getResource("index.html", location);
                    }
                });
    }
}
