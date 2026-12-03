package com.eventshare.controller;

import com.eventshare.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// Temporary Render ingress diagnostic. Remove after TRUSTED_PROXY_REGEX is verified.
@RestController
public class ClientIpDebugController {
    private final ClientIp clientIp;

    public ClientIpDebugController(ClientIp clientIp) {
        this.clientIp = clientIp;
    }

    // SecurityConfig restricts /api/admin/** to SUPER_ADMIN.
    @GetMapping("/api/admin/debug/client-ip")
    public ResponseEntity<ClientIpDebug> read(HttpServletRequest request) {
        var debug = new ClientIpDebug(request.getRemoteAddr(),
                Collections.list(request.getHeaders("X-Forwarded-For")), clientIp.resolve(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(debug);
    }

    public record ClientIpDebug(String remoteAddr, List<String> xForwardedFor, String resolvedClientIp) {}
}
