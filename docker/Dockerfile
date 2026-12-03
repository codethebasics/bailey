FROM eclipse-temurin:25-jre AS runtime

# curl: usado so pelo healthcheck do docker-compose.yml contra
# /actuator/health (feature/app-alert-triggers, M5 secao 26) - nao
# justificaria uma camada nova por si so, mas e o jeito mais simples de
# checar o health real da aplicacao (nao so a porta aberta).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY bailey-app/target/bailey-app.jar app.jar

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
