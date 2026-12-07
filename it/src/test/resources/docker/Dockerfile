# The environment of the integration tests: Maven 3.9 on Java 21, which the plugin needs, with JDK 11
# and JDK 17 next to it for the JVMs of the measured tests (-Djvm=/opt/jdk11/bin/java).
FROM eclipse-temurin:11-jdk AS jdk11
FROM eclipse-temurin:17-jdk AS jdk17
FROM maven:3.9.9-eclipse-temurin-21
COPY --from=jdk11 /opt/java/openjdk /opt/jdk11
COPY --from=jdk17 /opt/java/openjdk /opt/jdk17
# The Maven repository of the tests is a Docker volume mounted here; a new volume takes over this
# folder with its permissions, so the container user can write to it.
RUN mkdir -p /m2 && chmod 777 /m2
