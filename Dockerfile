# 道路データを作る一式（osmium・変換の道具・ダウンロード用の aria2・差分を当てる pyosmium・アップロード用の rclone）。使い方は README の「Publishing」
FROM eclipse-temurin:17-jdk-noble AS build
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon -q :converter:test :converter:installDist

FROM eclipse-temurin:17-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends osmium-tool python3 pyosmium curl aria2 rclone ca-certificates \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /src/converter/build/install/converter /opt/converter
COPY scripts /opt/scripts
ENV PATH=/opt/converter/bin:$PATH WORK=/work
VOLUME /work
ENTRYPOINT ["python3", "-I", "/opt/scripts/pipeline.py"]
