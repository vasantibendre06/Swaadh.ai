package ai.swaadh.config;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.catalina.connector.Connector;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * Phones only allow the microphone on https pages. When HTTPS_PORT and a keystore are set, the app also listens
 * there, next to its plain port. For trying the app on phones over Wi-Fi; a real restaurant puts a proper
 * certificate in front instead.
 */
@Component
class PhoneHttps implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {
    private static final Logger log = LoggerFactory.getLogger(PhoneHttps.class);

    private final int port;
    private final String keystore;
    private final String password;

    PhoneHttps(@Value("${swaadh.https-port:0}") int port, @Value("${swaadh.https-keystore:}") String keystore,
            @Value("${swaadh.https-keystore-password:}") String password) {
        this.port = port;
        this.keystore = keystore;
        this.password = password;
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        if (port <= 0) {
            return;
        }
        if (keystore.isBlank() || !Files.isReadable(Path.of(keystore))) {
            log.warn("HTTPS_PORT is set but the keystore {} can't be read, so there is no https port.", keystore);
            return;
        }
        Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
        connector.setPort(port);
        connector.setScheme("https");
        connector.setSecure(true);
        connector.setProperty("SSLEnabled", "true");
        SSLHostConfig host = new SSLHostConfig();
        SSLHostConfigCertificate certificate = new SSLHostConfigCertificate(host, SSLHostConfigCertificate.Type.UNDEFINED);
        certificate.setCertificateKeystoreFile(Path.of(keystore).toAbsolutePath().toString());
        certificate.setCertificateKeystorePassword(password);
        certificate.setCertificateKeystoreType("PKCS12");
        host.addCertificate(certificate);
        connector.addSslHostConfig(host);
        factory.addAdditionalConnectors(connector);
        log.info("Also serving https on port {} for phones.", port);
    }
}
