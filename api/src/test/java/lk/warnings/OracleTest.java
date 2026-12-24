package lk.warnings;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.util.UUID;

/** Every test gets a new throwaway Oracle, the same image as compose.yaml. It can never reach a real database. */
@SpringBootTest
@AutoConfigureMockMvc
abstract class OracleTest {
    static final String OWNER_PASSWORD = "t" + UUID.randomUUID().toString().substring(0, 20);
    static final String API_PASSWORD = "t" + UUID.randomUUID().toString().substring(0, 20);
    static final OracleContainer ORACLE = oracle();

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

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) {
        r.add("DB_URL", ORACLE::getJdbcUrl);
        r.add("APP_USER_PASSWORD", () -> OWNER_PASSWORD);
        r.add("API_DB_PASSWORD", () -> API_PASSWORD);
    }
}
