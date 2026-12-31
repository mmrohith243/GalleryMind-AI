FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew :backend:installDist --no-daemon

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /src/backend/build/install/backend /app
RUN mkdir -p /app/data
ENV PORT=8080
ENV HOST=0.0.0.0
ENV SQLITE_DB_PATH=/app/data/gallerymind_backend.db
EXPOSE 8080
CMD ["/app/bin/backend"]
