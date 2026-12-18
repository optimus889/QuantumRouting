FROM python:3.12-slim AS plot
WORKDIR /app
COPY src/main/python/requirements.txt src/main/python/
RUN pip install --no-cache-dir -r src/main/python/requirements.txt
COPY src/main/python/ src/main/python/
COPY src/main/resources/config/ src/main/resources/config/
ENTRYPOINT ["python", "-m", "src.main.python.plot"]

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src/main/resources/config/ src/main/resources/config/
COPY src/main/java/ src/main/java/
COPY src/test/java/ src/test/java/
RUN mvn -B -ntp package

FROM eclipse-temurin:21-jre AS simulator
WORKDIR /app
COPY --from=build /app/target/quantum-routing.jar .
COPY src/main/resources/config/ src/main/resources/config/
ENTRYPOINT ["java", "-jar", "quantum-routing.jar"]
CMD ["--headless"]
