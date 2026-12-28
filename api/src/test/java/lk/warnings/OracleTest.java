package lk.warnings;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.util.UUID;

/** Every test gets a new throwaway Oracle and mail inbox, the same images as compose.yaml. It can never reach a real database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)   // the real server, so the cookie settings count
@AutoConfigureMockMvc
public abstract class OracleTest {
    static final String OWNER_PASSWORD = "t" + UUID.randomUUID().toString().substring(0, 20);
    static final String API_PASSWORD = "t" + UUID.randomUUID().toString().substring(0, 20);
    protected static final String ADMIN_EMAIL = "admin@landalert.example";
    protected static final String ADMIN_PASSWORD = "t" + UUID.randomUUID();
    protected static final String PUSH_KEY = "t" + UUID.randomUUID();
    static final OracleContainer ORACLE = oracle();
    protected static final GenericContainer<?> MAIL = mail();
    protected static final FakePush PUSH = new FakePush();

    @SuppressWarnings("resource")
    private static GenericContainer<?> mail() {
        GenericContainer<?> c = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.34.0")).withExposedPorts(1025, 8025);
        c.start();
        return c;
    }

    @SuppressWarnings("resource")   // lives until the tests end; Testcontainers removes it
    private static OracleContainer oracle() {
        OracleContainer c = new OracleContainer(DockerImageName.parse("gvenzl/oracle-free:23.26.4-slim-faststart"))
            .withUsername("warnings").withPassword(OWNER_PASSWORD)
            .withEnv("API_DB_PASSWORD", API_PASSWORD)
            .withCopyFileToContainer(MountableFile.forHostPath("../database/01-api-user.sh", 0755), "/container-entrypoint-initdb.d/01-api-user.sh")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(2L << 30));
        c.start();
        return c;
    }

    /** The owner of the tables, for what the API's own account cannot do, such as moving a time into the past. */
    protected static JdbcClient owner() {
        return JdbcClient.create(ownerDatabase());
    }

    protected static DriverManagerDataSource ownerDatabase() {
        return new DriverManagerDataSource(ORACLE.getJdbcUrl(), "warnings", OWNER_PASSWORD);
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("app.admin-news-every", () -> "PT10H");   // the tests send these mails themselves
        r.add("app.alerts-every", () -> "PT10H");   // and these alerts
        r.add("DB_URL", ORACLE::getJdbcUrl);
        r.add("APP_USER_PASSWORD", () -> OWNER_PASSWORD);
        r.add("API_DB_PASSWORD", () -> API_PASSWORD);
        r.add("ADMIN_EMAIL", () -> ADMIN_EMAIL);
        r.add("ADMIN_PASSWORD", () -> ADMIN_PASSWORD);
        r.add("PUSH_KEY", () -> PUSH_KEY);
        r.add("app.push-test-service", PUSH::address);
        r.add("MAIL_HOST", MAIL::getHost);
        r.add("MAIL_PORT", () -> MAIL.getMappedPort(1025));
    }
}
