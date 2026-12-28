# Compila y ejecuta solo el servidor. No hace falta el SDK de Android.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
RUN sh gradlew :server:installDist --no-daemon --console=plain

FROM eclipse-temurin:17-jre
RUN useradd --system --no-create-home sellpoint
COPY --from=build /src/server/build/install/server /app
USER sellpoint
# La hora de los tickets y el corte del día son los de España, no los del servidor
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -Duser.timezone=Europe/Madrid"
EXPOSE 8080
CMD ["/app/bin/server"]
