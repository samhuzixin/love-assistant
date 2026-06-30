FROM eclipse-temurin:21-jre-noble

WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends nodejs npm \
    && npm config set registry https://registry.npmmirror.com \
    && npm install -g @amap/amap-maps-mcp-server \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*

COPY target/love-assistant-0.0.1-SNAPSHOT.jar /app/love-assistant.jar
COPY mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar /app/mcp-server.jar

EXPOSE 8123 8127

CMD ["bash", "-c", "java -jar /app/mcp-server.jar & MCP_PID=$!; until timeout 1 bash -c '</dev/tcp/127.0.0.1/8127' 2>/dev/null; do echo 'Waiting for mcp-server on 8127...'; sleep 2; done; echo 'mcp-server started.'; java -jar /app/love-assistant.jar --spring.profiles.active=prod; kill $MCP_PID"]
