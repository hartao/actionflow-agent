# 构建只在本地或 CI 执行；2C2G 服务器只拉取最终运行镜像。
FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY apps/core-api/pom.xml apps/core-api/pom.xml
COPY apps/core-api/mvnw apps/core-api/mvnw
COPY apps/core-api/.mvn apps/core-api/.mvn
COPY apps/core-api/src apps/core-api/src
COPY apps/web apps/web
RUN sed -i 's/\r$//' apps/core-api/mvnw \
    && chmod +x apps/core-api/mvnw \
    && cd apps/core-api && ./mvnw --no-transfer-progress -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --create-home actionflow
WORKDIR /app
COPY --from=build /workspace/apps/core-api/target/core-api-0.0.1-SNAPSHOT.jar /app/app.jar
USER actionflow
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
