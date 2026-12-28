package ai.swaadh.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Phones only allow the microphone on https pages. When the app also serves https (see {@link PhoneHttps}), a
 * guest page opened over plain http from another device, for example from a QR code printed with the http
 * address, is sent to the same page on the https port. This computer's own browser (localhost) is left alone.
 */
@Component
class GuestPagesOverHttps extends OncePerRequestFilter {
    private final int httpsPort;

    GuestPagesOverHttps(@Value("${swaadh.https-port:0}") int port, @Value("${swaadh.https-keystore:}") String keystore) {
        this.httpsPort = port > 0 && !keystore.isBlank() && Files.isReadable(Path.of(keystore)) ? port : 0;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String host = request.getServerName();
        return httpsPort == 0 || request.isSecure() || !request.getRequestURI().startsWith("/t/")
                || host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getServerName().contains(":") ? "[" + request.getServerName() + "]" : request.getServerName();
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", "https://" + host + ":" + httpsPort + request.getRequestURI());
    }
}
