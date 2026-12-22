# 1단계: 빌드
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

# 의존성만 먼저 받아 Docker 레이어 캐시를 활용한다.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null

COPY src src
RUN ./gradlew bootJar --no-daemon -x test

# 2단계: 실행
FROM eclipse-temurin:25-jre
WORKDIR /app

COPY --from=build /app/build/libs/*-SNAPSHOT.jar app.jar

ENV SPRING_PROFILES_ACTIVE=prod
# Render Free 인스턴스(RAM 512MB)에 맞춰 힙을 컨테이너 메모리의 50%(256MB)로 제한한다.
# 힙 말고도 클래스 정보·컴파일된 코드 등으로 약 180MB를 쓴다. 75%(384MB)면 합이 512MB를 넘어 강제 종료될 수 있다.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
