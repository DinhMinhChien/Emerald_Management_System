# FROM eclipse-temurin:21-jdk

# WORKDIR "/emerald-manager-system"

# COPY . .
# COPY ./mvnw ./
# COPY ./.mvn ./.mvn
# COPY pom.xml ./

# RUN chmod +x mvnw
# # RUN ./mvnw dependency:go-offline

# CMD ["./mvnw", "spring-boot:run"]