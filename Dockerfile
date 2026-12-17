
# Build stage
FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy Maven configuration
COPY pom.xml .

# Create the required Java package directory
RUN mkdir -p src/main/java/com/example/students

# Copy your existing Java file into Maven source structure
COPY StudentRecords.java src/main/java/com/example/students/StudentRecords.java

# Build Spring Boot application
RUN mvn clean package -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jre

WORKDIR /app

# Copy generated JAR
COPY --from=build /app/target/student-records-1.0.0.jar app.jar

# Application port
EXPOSE 8080

ENV PORT=8080

# Start Spring Boot
ENTRYPOINT ["sh", "-c", "java -jar app.jar --server.port=${PORT:-8080}"]
