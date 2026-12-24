FROM eclipse-temurin:17.0.21.1_2-jdk-noble@sha256:e1023fefc4dc08fe5d48911edd23a43534c131cd06565857761a6485c59066c4 AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
# Tests need Docker, so they run in CI and with "mvnw test", not here.
RUN --mount=type=cache,target=/root/.m2 sh mvnw -B -q -ntp package -DskipTests \
 && java -Djarmode=tools -jar target/api.jar extract --layers --launcher --destination /out

FROM eclipse-temurin:17.0.21.1_2-jre-noble@sha256:f6a19c1962bad247c71c7a265ea3bd4798a09791fd09b5b43ef91cca6c70902e
WORKDIR /app
COPY --from=build /out/dependencies/ ./
COPY --from=build /out/spring-boot-loader/ ./
COPY --from=build /out/snapshot-dependencies/ ./
COPY --from=build /out/application/ ./
USER 10001
EXPOSE 8301
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
