package com.eventshare.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;

import com.cloudinary.Cloudinary;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(OutputCaptureExtension.class)
class CloudinaryPhotoStorageTest {
    @Test
    void sendsSignedMultipartAndLogsRedactedProviderFailure(CapturedOutput output) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var request = new AtomicReference<String>();
        var path = new AtomicReference<String>();
        server.createContext("/", exchange -> {
            try (exchange) {
                path.set(exchange.getRequestURI().getPath());
                request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
                byte[] reply = """
                        {"error":{"message":"Invalid Signature: bad-signature for sample-key, sample-secret"}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(401, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try {
            var storage = new CloudinaryPhotoStorageService("sample-cloud", "sample-key", "sample-secret");
            var client = (Cloudinary) ReflectionTestUtils.getField(storage, "cloudinary");
            client.config.uploadPrefix = "http://127.0.0.1:" + server.getAddress().getPort();
            UUID eventId = UUID.randomUUID();
            assertThatIOException().isThrownBy(() -> storage.store(
                    eventId, new ByteArrayInputStream(new byte[] {1, 2, 3}), "jpg"))
                    .withMessage("Cloudinary upload failed");
            assertThat(path.get()).isEqualTo("/v1_1/sample-cloud/image/upload");
            assertThat(request.get()).contains("name=\"file\"; filename=\"", ".jpg", "events/" + eventId,
                    "name=\"public_id\"", "name=\"api_key\"", "name=\"signature\"", "\u0001\u0002\u0003",
                    "name=\"transformation\"", "fl_force_strip");
            assertThat(output.getAll()).contains("configured for cloud sample-cloud",
                    "UploadRejected", "HTTP status=401", "Invalid")
                    .doesNotContain("sample-key", "sample-secret", "bad-signature");
        } finally {
            server.stop(0);
        }
    }
}
