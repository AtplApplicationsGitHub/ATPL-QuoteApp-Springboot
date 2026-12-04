# ---- build stage: compile the jar from source ----
# The jar is gitignored, so the deploy MUST build it here — otherwise `docker build`
# would bake whatever stale jar happened to sit in target/ on the host.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# GitHub Packages auth for the private adventsys-platform-core dependency
# (the <id>github</id> repo in pom.xml). Passed as build args by docker-compose.
# These live only in this discarded build stage, never in the runtime image.
ARG GITHUB_ACTOR=AtplApplicationsGitHub
ARG GITHUB_PAT
ENV GITHUB_ACTOR=$GITHUB_ACTOR GITHUB_PAT=$GITHUB_PAT
COPY ci/maven-settings.xml /root/.m2/settings.xml

# Resolve dependencies first (cached while pom.xml is unchanged), then build.
COPY pom.xml .
RUN mvn -B -ntp -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -B -ntp -DskipTests clean package

# ---- runtime stage ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/ok-quotes-1.0.0-SNAPSHOT.jar app.jar
# Matches server.port's default (QUOTES_PORT, application.yml). Documentation only
# under network_mode: host, but wrong here is worse than absent.
EXPOSE 8095
ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-jar", "app.jar"]
