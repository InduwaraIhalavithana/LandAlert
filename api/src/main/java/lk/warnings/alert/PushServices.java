package lk.warnings.alert;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;

/**
 * The only servers an alert is ever sent to. The address of a device comes from the visitor, so without this list anyone could make our
 * server call any address, also inside our own network.
 */
@Component
class PushServices {
    /** Chrome and Android, Firefox, Edge, and Safari. A dot in front: any name that ends so. */
    private static final List<String> HOSTS = List.of("fcm.googleapis.com", ".push.services.mozilla.com", ".notify.windows.com", ".push.apple.com");

    /** Only tests set it: the start of the addresses of a made-up push service on this computer. */
    private final String test;

    PushServices(@Value("${app.push-test-service}") String test) {
        this.test = test;
    }

    boolean knows(String endpoint) {
        if (!test.isEmpty() && endpoint.startsWith(test + "/")) return true;
        try {
            URI uri = new URI(endpoint);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getFragment() != null) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return HOSTS.stream().anyMatch(h -> h.startsWith(".") ? host.endsWith(h) : host.equals(h));
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
