package ai.swaadh.staff;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;

import org.springframework.stereotype.Component;

import ai.swaadh.config.AppSettings;
import jakarta.servlet.http.HttpServletRequest;

/** The address phones should use. "localhost" would only work on this computer, so it becomes the Wi-Fi address. */
@Component
class PublicAddress {
    private final AppSettings settings;

    PublicAddress(AppSettings settings) {
        this.settings = settings;
    }

    String base(HttpServletRequest request) {
        if (settings.publicUrl() != null && !settings.publicUrl().isBlank()) {
            return settings.publicUrl().strip().replaceAll("/+$", "");
        }
        String host = request.getServerName();
        if (host.equals("localhost") || host.equals("127.0.0.1")) {
            host = wifiAddress(host);
        }
        return request.getScheme() + "://" + host + ":" + request.getServerPort();
    }

    /** Asks the system which network address it would use. Connecting a datagram socket sends nothing. */
    private static String wifiAddress(String fallback) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, (byte) 255, (byte) 255, (byte) 255}), 9));
            InetAddress address = socket.getLocalAddress();
            return address.isAnyLocalAddress() || address.isLoopbackAddress() ? fallback : address.getHostAddress();
        } catch (Exception e) {
            return fallback;
        }
    }
}
