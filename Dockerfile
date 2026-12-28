# The Swaadh backend, with the web apps inside it, for a small server such as Render's free plan.
# Build: docker build -t swaadh .   Run: docker run -p 8090:8090 -e DATABASE_URL=... swaadh

FROM node:24-alpine AS web
WORKDIR /src
COPY package.json package-lock.json tsconfig.json ./
COPY shared shared
COPY customer customer
COPY kitchen kitchen
COPY staff staff
RUN npm ci && npm run build

FROM maven:3.9-eclipse-temurin-17 AS api
WORKDIR /src
COPY --from=web /src/customer/dist customer/dist
COPY --from=web /src/kitchen/dist kitchen/dist
COPY --from=web /src/staff/dist staff/dist
COPY site site
COPY backend backend
RUN mvn -q -f backend/pom.xml package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=api /src/backend/target/swaadh.jar swaadh.jar
# Free servers have about 512 MB: keep Java small.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1"
EXPOSE 8090
CMD ["java", "-jar", "swaadh.jar"]
