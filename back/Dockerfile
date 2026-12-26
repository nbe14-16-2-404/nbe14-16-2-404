# 1단계: 빌드
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

# 의존성만 먼저 받아 Docker 레이어 캐시를 활용한다.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null

COPY src src
RUN ./gradlew bootJar --no-daemon -x test
# jar 하나로 묶인 라이브러리를 풀어 둔다. AOT 캐시는 풀어 둔 jar에서만 쓸 수 있다.
RUN cp build/libs/*-SNAPSHOT.jar app.jar && java -Djarmode=tools -jar app.jar extract --destination extracted

# 2단계: 실행
FROM eclipse-temurin:25-jre
WORKDIR /app

COPY --from=build /app/extracted/lib lib
COPY --from=build /app/extracted/app.jar app.jar

ENV SPRING_PROFILES_ACTIVE=prod
# Render Free 인스턴스(RAM 512MB)에 맞춰 힙을 컨테이너 메모리의 50%(256MB)로 제한한다.
# 힙 말고도 클래스 정보·컴파일된 코드 등으로 약 180MB를 쓴다. 75%(384MB)면 합이 512MB를 넘어 강제 종료될 수 있다.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC"

# 부팅을 줄이려고, 앱을 한 번 켰다 끄면서 불러온 클래스 정보를 AOT 캐시(app.aot)로 저장한다.
# - 운영 DB 대신 메모리 DB(H2)를 쓰고, 아래 값은 모두 이 단계에서만 쓰는 가짜 값이다.
# - 힙을 256MB로 고정한다. 빌드 서버의 메모리가 크면 힙 설정이 실행할 때와 달라져 캐시를 못 쓸 수 있다.
# - 실패해도 배포는 막지 않고 경고만 남긴다. 캐시가 없거나 덜 만들어지면 부팅이 느려질 뿐이다.
#   종료 코드와 파일을 둘 다 본다. 캐시만 못 만들면 종료 코드가 0이고, 앱이 켜지다 실패하면 덜 만들어진 파일이 남는다.
RUN DB_URL="jdbc:h2:mem:aot;MODE=PostgreSQL" DB_USERNAME=sa DB_PASSWORD= \
    SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.h2.Driver \
    CUSTOM__DICTIONARY__PREFETCH_ENABLED=false \
    CUSTOM__JWT__SECRET_KEY=aot-build-only-dummy-key-0123456789abcdef0123456789abcdef \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__KAKAO__CLIENT_ID=dummy \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__KAKAO__CLIENT_SECRET=dummy \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__NAVER__CLIENT_ID=dummy \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__NAVER__CLIENT_SECRET=dummy \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__GOOGLE__CLIENT_ID=dummy \
    SPRING__SECURITY__OAUTH2__CLIENT__REGISTRATION__GOOGLE__CLIENT_SECRET=dummy \
    java -Xmx256m -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar app.jar \
    && [ -s app.aot ] \
    || echo "경고: AOT 캐시를 제대로 만들지 못했습니다. 서버는 켜지지만 부팅이 느릴 수 있습니다."

EXPOSE 8080
# -Xms64m을 빼면 안 된다. RAM 512MB에서는 힙이 8MB로 시작해 캐시를 읽을 자리가 모자라고, 그러면 앱이 켜지지 않는다.
ENTRYPOINT ["java", "-Xms64m", "-XX:AOTCache=app.aot", "-jar", "app.jar"]
