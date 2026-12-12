FROM eclipse-temurin:25-jre

ENV TZ=Asia/Shanghai
WORKDIR /data

COPY target/data-flow-server-*.jar /data/app.jar

EXPOSE 10022

ENTRYPOINT ["sh", "-c", "java $VM_OPTS -jar /data/app.jar"]
