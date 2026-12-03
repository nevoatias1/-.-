FROM node:22-alpine AS client-build
WORKDIR /build/client
COPY client/package*.json ./
RUN npm ci
COPY client/ ./
ENV VITE_API_URL="" VITE_PUBLIC_APP_URL=""
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-21 AS server-build
WORKDIR /build/server
COPY server/pom.xml ./
COPY server/src/main/ ./src/main/
COPY --from=client-build /build/client/dist/ ./src/main/resources/static/
RUN mvn -B -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 10001 app && adduser -S -D -H -u 10001 -G app app
WORKDIR /app
COPY --from=server-build /build/server/target/server-0.0.1-SNAPSHOT.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
