FROM eclipse-temurin:25-jre AS runtime

WORKDIR /app
COPY bailey-app/target/bailey-app.jar app.jar

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
