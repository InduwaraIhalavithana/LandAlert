package lk.warnings;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** The website's real nginx.conf in front of a stand-in API that repeats the visitor address it was told. */
class NginxTest {
    private static final String ECHO = "server { listen 8301; location / { return 200 \"$http_x_forwarded_for\"; } }";

    @Test void a_faked_address_is_replaced_and_a_huge_request_stops_at_nginx() throws Exception {
        var from = Pattern.compile("FROM (nginx\\S+)").matcher(Files.readString(Path.of("../web/Dockerfile")));
        assertTrue(from.find());
        DockerImageName image = DockerImageName.parse(from.group(1)).asCompatibleSubstituteFor("nginx");
        String conf = "/etc/nginx/conf.d/default.conf";
        try (Network net = Network.newNetwork();
             GenericContainer<?> api = new GenericContainer<>(image).withNetwork(net).withNetworkAliases("api")
                 .withCopyToContainer(Transferable.of(ECHO), conf).withExposedPorts(8301);
             GenericContainer<?> web = new GenericContainer<>(image).withNetwork(net)
                 .withCopyFileToContainer(MountableFile.forHostPath("../web/nginx.conf"), conf).withExposedPorts(8080)) {
            api.start();
            web.start();
            URI uri = URI.create("http://" + web.getHost() + ":" + web.getMappedPort(8080) + "/api/v1/session");
            HttpClient http = HttpClient.newHttpClient();
            var seen = http.send(HttpRequest.newBuilder(uri).header("X-Forwarded-For", "9.9.9.9").build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, seen.statusCode());
            assertTrue(seen.body().matches("[0-9a-f.:]+") && !seen.body().contains("9.9.9.9"), "The API was told: " + seen.body());
            var huge = http.send(HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.ofString("x".repeat(70_000))).build(),
                HttpResponse.BodyHandlers.ofString());
            assertEquals(413, huge.statusCode());
        }
    }
}
