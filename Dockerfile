FROM eclipse-temurin:21-jdk AS build
ARG MAVEN_OPTS="-Xmx512m"
ENV MAVEN_OPTS="${MAVEN_OPTS}"
WORKDIR /app
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --create-home --uid 10001 blog \
    && mkdir -p /data/uploads \
    && chown -R blog:blog /data
COPY --from=build /app/target/lucas-blog-server-1.0.0.jar /app/app.jar
USER blog
ENV TZ=Asia/Shanghai
ENV BLOG_UPLOAD_DIR=/data/uploads
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/app.jar"]
