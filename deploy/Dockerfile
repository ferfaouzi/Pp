# À construire depuis la racine du dépôt : docker build -f deploy/Dockerfile -t tunisoum-server .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY domain domain
COPY server server
COPY app/src/main/assets/catalog.json app/src/main/assets/catalog.json
# Le serveur n'a pas besoin du SDK Android.
RUN sed -i '/include(":app")/d; s/":app", *//; s/, *":app"//' settings.gradle.kts && ./gradlew --no-daemon :server:installDist

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 tunisoum && mkdir /media-store && chown tunisoum /media-store
COPY --from=build /src/server/build/install/tunisoum-server /opt/tunisoum
USER tunisoum
ENV TUNISOUM_MEDIA_DIR=/media-store
EXPOSE 8080
CMD ["/opt/tunisoum/bin/tunisoum-server"]
