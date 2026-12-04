# Image du serveur GalleWork (Spring Boot), construite par Render depuis le dépôt GitHub.

# 1. Compilation avec Maven (tests lancés à part, avant le push)
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package -DskipTests && cp target/*.jar app.jar

# 2. Exécution : JRE seul, utilisateur sans droits
FROM eclipse-temurin:17-jre
WORKDIR /app
# Dossier des PDF en mode STORAGE_TYPE=local (en production : Supabase Storage)
RUN useradd --system --uid 10001 gallework && mkdir -p /app/uploads && chown gallework /app/uploads
COPY --from=build /app/app.jar app.jar
USER gallework
# Render fournit PORT ; mémoire adaptée aux petites instances (512 Mo)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
