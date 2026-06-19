FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY src src
RUN javac --release 21 -d out src/*.java

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/out out
RUN mkdir data && chown 10001 data
USER 10001
ENV BIND=0.0.0.0
EXPOSE 6380
ENTRYPOINT ["java","-cp","out","Ember"]
