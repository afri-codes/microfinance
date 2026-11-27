# Runtime image (BP-78). Build the jar first (./mvnw package); CI builds, scans, signs and pushes this image.
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app app \
    && mkdir -p /data/uploads /data/keystores && chown -R app:app /data
WORKDIR /app
COPY --chown=app:app target/microfinance-*.jar app.jar
USER app
ENV PROFILE=prod JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 6010
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s CMD wget -qO- http://localhost:6010/actuator/health/liveness || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
