FROM maven:3.9-eclipse-temurin-11

WORKDIR /root/QuantumRouting
# The simulator writes plot data here even without a running plotter.
RUN mkdir -p /root/plot
COPY pom.xml ./
COPY src/ ./src/
RUN mvn -B -ntp compile

RUN mkdir -p dist
CMD ["bash"]
