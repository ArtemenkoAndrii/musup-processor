FROM eclipse-temurin:25-jre

WORKDIR /app

# Copy distribution
COPY build/install/musup-processor/ ./

# Copy config files explicitly so logback and Micronaut can find them
COPY src/main/resources/logback.xml /app/config/logback.xml
COPY src/main/resources/application.yml /app/config/application.yml
COPY src/main/resources/application-prod.yml /app/config/application-prod.yml

RUN chmod +x bin/musup-processor

ENV MICRONAUT_ENVIRONMENTS=prod
ENV MICRONAUT_CONFIG_FILES=/app/config/application.yml
ENV PORT=8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Dlogback.configurationFile=/app/config/logback.xml"

EXPOSE 8080

CMD ["bin/musup-processor"]