FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B -DskipTests package \
    && java -Djarmode=tools -jar target/riskledger.jar extract --destination /app

FROM eclipse-temurin:21-jre
RUN useradd --system app && mkdir /app && chown app /app
USER app
WORKDIR /app
COPY --from=build --chown=app /app .
# Sized for a 512 MB container. The simple compiler and collector start faster and use less memory.
ENV JAVA_TOOL_OPTIONS="-Xmx192m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
# Start once without a database and save the loaded classes, so that later starts take much less CPU time.
RUN DB_PASSWORD=unused JWT_SECRET=only-for-this-build-step-0123456789 ADMIN_PASSWORD=only-for-this-build \
    java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh \
    -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
    -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
    -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
    -jar riskledger.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-jar", "riskledger.jar"]
