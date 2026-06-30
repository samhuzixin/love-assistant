# Spring Boot Server、MCP 与非阻塞 IO 学习笔记

整理日期：2026-06-04

这份笔记整理了今天围绕 Spring Boot Server、MCP HTTP/SSE transport、Spring MVC、WebFlux、Servlet、Reactive Stack、TCP/HTTP 非阻塞 IO 的讨论，方便之后复盘。

## 1. MCP 中的 SSE 协议是不是 MCP 特有的

结论：**SSE 不是 MCP 特有协议**。

SSE 全称是 Server-Sent Events，是 Web/HTTP 里的通用服务端推送机制。浏览器里的 `EventSource` 就是基于 SSE 的。

SSE 的基本特点：

- 客户端发起 HTTP 连接。
- 服务端保持连接不断开。
- 服务端通过 `text/event-stream` 持续向客户端推送事件。
- 主要方向是 `server -> client`。

MCP 里的 `HTTP with SSE` 不是发明了 SSE，而是把 SSE 用作 MCP 消息传输的一部分。MCP 特有的是：规定如何通过 SSE 和 HTTP POST 承载 MCP 的 JSON-RPC 消息。

2024-11-05 版本 MCP 的 HTTP+SSE 大致是双 endpoint：

```text
Client --GET /sse------------------> MCP Server
Client <--SSE event: endpoint-------- MCP Server

Client --POST endpoint(JSON-RPC)---> MCP Server
Client <--SSE message(JSON-RPC)------ MCP Server
```

也就是：

- SSE endpoint：客户端连接后，用于接收服务端消息。
- POST endpoint：客户端向服务端发送 MCP JSON-RPC 消息。

一句话：**SSE 是通用 HTTP 推送技术；MCP 特有的是用 SSE + POST 承载 MCP JSON-RPC 消息的传输规则。**

参考：

- <https://modelcontextprotocol.io/specification/2024-11-05/basic/transports>

## 2. MCP Streamable HTTP 是不是 MCP 独有

结论：**Streamable HTTP 是 MCP 规范定义的标准 transport mechanism，但它底层使用的 HTTP、POST、GET、SSE 都不是 MCP 独有的。**

MCP 2025-03-26 规范里有这样一层意思：

```text
The protocol currently defines two standard transport mechanisms:
1. stdio
2. Streamable HTTP
```

所以更严谨的说法是：

> Streamable HTTP 是 MCP 规范定义的标准传输机制，不是 HTTP 标准里原生叫这个名字的通用协议。

它不是说 MCP 发明了 HTTP 流式传输能力，而是 MCP 定义了一套基于 HTTP POST/GET、可选 SSE、JSON-RPC 消息、MCP endpoint、session header 等规则的传输方式。

参考：

- <https://modelcontextprotocol.io/specification/2025-03-26/basic/transports>

## 3. Streamable HTTP 和旧 HTTP+SSE 的区别

旧 `HTTP with SSE` 是双 endpoint：

```text
GET  /sse       -> 建立 SSE 连接，服务端推消息
POST /message   -> 客户端发 JSON-RPC 消息
```

新版 `Streamable HTTP` 更像单一 MCP endpoint：

```text
POST /mcp       -> 客户端发送 JSON-RPC
GET  /mcp       -> 可选，打开 SSE 流接收服务端主动消息
```

POST 响应可以是普通 JSON：

```http
Content-Type: application/json
```

也可以是 SSE 流：

```http
Content-Type: text/event-stream
```

对比：

| 维度 | 旧 HTTP+SSE | 新 Streamable HTTP |
|---|---|---|
| endpoint | SSE endpoint + POST endpoint 两个 | 一个 MCP endpoint 支持 GET/POST |
| 客户端发消息 | POST 到服务端给出的 endpoint | 每条 JSON-RPC 消息通过 POST |
| 服务端回消息 | 主要通过长期 SSE 连接 | 普通 JSON 或 SSE stream |
| SSE 是否必须 | 基本绑定 SSE | SSE 是可选能力 |
| 协议版本 | 2024-11-05 | 2025-03-26 |
| 状态 | 旧方案，兼容用 | 新标准传输 |

一句话：**SSE 是通用服务端推送技术；Streamable HTTP 是 MCP 对 HTTP 通信方式的新标准封装。新版不是不用 SSE，而是把 SSE 从固定双端点架构变成按需流式返回/监听的能力。**

## 4. Spring AI MCP Server 的 WebFlux 模式怎么实现

Spring AI MCP Server 的 WebFlux 模式，是用 Spring WebFlux 的响应式 HTTP/SSE 路由来承载 MCP transport。

官方对应 starter：

```xml
<artifactId>spring-ai-starter-mcp-server-webflux</artifactId>
```

可配置服务协议：

```yaml
spring:
  ai:
    mcp:
      server:
        protocol: STREAMABLE
```

也可以是 `SSE` 或 `STATELESS`。

大致链路：

```text
MCP Client
  |
  | HTTP POST / GET / SSE
  v
Spring WebFlux RouterFunction / Handler
  |
  v
WebFlux MCP Transport Provider
  |
  v
McpSyncServer 或 McpAsyncServer
  |
  v
Tools / Resources / Prompts
```

Spring AI WebFlux starter 做的事大致是：

1. 引入 WebFlux 和 MCP WebFlux transport。
2. Spring Boot 自动配置 MCP Server。
3. 注册响应式 HTTP endpoint。
4. 客户端通过 HTTP/SSE 发送 MCP JSON-RPC 消息。
5. Transport provider 把 HTTP 请求转换成 MCP 消息。
6. MCP Server 调用 tools、resources、prompts。
7. 结果通过 JSON 或 SSE stream 返回。

参考：

- <https://docs.spring.io/spring-ai/reference/api/mcp/mcp-server-boot-starter-docs.html>

## 5. WebFlux 和 WebMVC 的区别

WebMVC 和 WebFlux 的 MCP 协议层不变，区别主要在 Spring Web 栈和线程模型。

| 维度 | WebMVC | WebFlux |
|---|---|---|
| Starter | `spring-ai-starter-mcp-server-webmvc` | `spring-ai-starter-mcp-server-webflux` |
| Spring Web 栈 | Servlet / `DispatcherServlet` | Reactive / `DispatcherHandler` |
| 编程模型 | 同步阻塞 | 异步非阻塞 |
| 常见服务器 | Tomcat、Jetty、Undertow | Reactor Netty，也可 Tomcat/Jetty/Undertow |
| 返回风格 | 普通对象、字符串、JSON | `Mono<T>`、`Flux<T>` |
| 适合场景 | 普通 Spring Boot Web、JDBC、MyBatis、JPA | SSE、WebSocket、流式响应、大量外部 HTTP 调用 |
| SSE 实现 | Servlet 流式响应 | `Flux` 响应式流 |

注意：

如果项目同时有 `spring-boot-starter-web` 和 `spring-boot-starter-webflux`，Spring Boot 通常会优先按 Servlet/WebMVC 应用处理。普通 MVC 项目建议使用 WebMVC starter，不要混用。

## 6. Web 层一般做什么

Web 层主要负责 HTTP 请求进出，不是主要做连接池管理。

典型职责：

- 监听端口，接收客户端请求。
- 根据 URL 和 HTTP method 路由到 Controller/Handler。
- 解析 path、query、body、header、cookie。
- 参数绑定和校验。
- 认证、鉴权、CORS、过滤器、拦截器。
- 调用业务层。
- 将业务结果序列化为 JSON、HTML、SSE、文件流等响应。
- 统一异常处理。
- 管理请求生命周期，例如超时、取消、长连接响应。

请求链路：

```text
HTTP 请求
  ↓
Web Server / Web 框架
  ↓
Controller / Handler
  ↓
Service 业务层
  ↓
Repository / Client
  ↓
HTTP 响应
```

连接池通常不是 Web 层业务代码直接管理：

- 客户端访问你的服务：底层 Tomcat、Jetty、Undertow、Netty 管 TCP 连接、keep-alive、线程或 event loop。
- 你的服务访问外部 HTTP：HTTP Client 管连接池，如 WebClient/Reactor Netty、Apache HttpClient、OkHttp。
- 数据库连接：HikariCP、Druid 等连接池管理。

一句话：**Web 层是 HTTP 入口层，负责请求进出、路由、协议适配和响应组织；连接池更多由底层 Web Server、HTTP Client、数据库 Client 管理。**

## 7. WebMVC/WebFlux 框架属于哪一层

WebMVC/WebFlux 主要属于 Web 层/表现层/接入层。

但它们不仅仅是 Controller，还包括一整套请求处理基础设施：

```text
客户端请求
  ↓
Web Server
Tomcat / Jetty / Undertow / Netty
  ↓
Web 框架层
Spring MVC / Spring WebFlux
  ↓
Controller / Handler
  ↓
Service 业务层
  ↓
Repository / 外部 API Client
```

Spring MVC 典型链路：

```text
Tomcat 接收 HTTP 请求
  ↓
DispatcherServlet
  ↓
HandlerMapping 找 Controller
  ↓
HandlerAdapter 调用方法
  ↓
HttpMessageConverter 写 JSON 响应
```

WebFlux 典型链路：

```text
Netty / Servlet 容器接收请求
  ↓
DispatcherHandler
  ↓
RouterFunction 或 HandlerMapping
  ↓
HandlerFunction / Controller
  ↓
Encoder / Decoder 写响应
```

一句话：**WebMVC/WebFlux 是 Web 层框架和基础设施；它们把请求转发给 Service、Repository、外部 Client 等更下层。**

## 8. Spring MVC 底层能不能用 Netty

结论：**常规 Spring MVC 不直接基于 Netty。Spring MVC 绑定的是 Servlet 模型，通常底层是 Tomcat、Jetty、Undertow。**

关系：

```text
Spring MVC
  → Servlet API
  → Tomcat / Jetty / Undertow
```

WebFlux 关系：

```text
Spring WebFlux
  → Reactive Streams / HttpHandler
  → Reactor Netty / Tomcat / Jetty / Undertow
```

Netty 和 WebFlux 也不是绝对绑定：

- Spring Boot + WebFlux 默认常用 Reactor Netty。
- WebFlux 也可以跑在 Tomcat、Jetty、Undertow 上。
- Netty 也可以被 gRPC、网关、RPC、自定义 TCP 服务、WebClient 等使用。

同一个项目里可以同时出现：

```text
Spring MVC 处理入站 HTTP 请求：Tomcat
WebClient 调外部服务：Reactor Netty
gRPC/自定义 TCP 服务：Netty
```

这时 Netty 是作为客户端 HTTP 库或另一个网络组件使用，不是 MVC 的底层 Web Server。

一句话：**Spring MVC 和 Netty不是天然组合；WebFlux 默认常用 Netty，但 WebFlux 也不只绑定 Netty。**

## 9. Servlet 和 Reactive Stack 的核心设计差异

核心差异之一是线程模型，但不止线程模型。

### Servlet / Spring MVC

Servlet 是传统同步阻塞模型。

```text
一个 HTTP 请求进来
  ↓
容器分配一个工作线程
  ↓
Controller 执行业务逻辑
  ↓
调用数据库 / 外部 HTTP / 文件 IO
  ↓
线程阻塞等待结果
  ↓
写响应
  ↓
线程归还线程池
```

也就是常说的：

```text
request-per-thread
```

优点：

- 编程直觉简单。
- 调试容易。
- 代码线性。
- 和 JDBC、MyBatis、JPA 这类阻塞库天然匹配。

缺点：

- 大量慢 IO 或长连接时，线程容易被占满。
- 每个线程有栈内存和调度成本。
- 高并发下需要更多线程资源。

### Reactive Stack / WebFlux

Reactive Stack 是异步非阻塞模型。

```text
一个 HTTP 请求进来
  ↓
event loop 接收请求
  ↓
执行到外部 IO 时注册回调/订阅
  ↓
线程不阻塞，继续处理别的请求
  ↓
IO 完成后事件触发
  ↓
继续后续处理
  ↓
写响应
```

典型返回：

```java
Mono<Result>
Flux<Event>
```

优点：

- 适合大量并发连接。
- 适合 SSE、WebSocket、流式响应。
- 适合大量外部 HTTP 调用。
- 慢 IO 多时，线程利用率更高。

缺点：

- 代码理解成本更高。
- 调试链路更绕。
- 如果在 event-loop 中调用阻塞代码，会拖垮系统。
- 最好配套非阻塞库，例如 WebClient、R2DBC、Reactive Redis。

一句话：**Servlet/MVC 的核心是线程处理请求，阻塞等待结果；Reactive/WebFlux 的核心是事件驱动，非阻塞等待结果，用响应式流表达后续处理。**

## 10. Reactive Stack 遇到外部 IO 阻塞时会自动检测吗

结论：**不会自动检测阻塞后再切换模式。**

Reactive Stack 能不能非阻塞，取决于你调用的外部 IO API 本身是不是非阻塞/异步实现。

非阻塞 HTTP 示例：

```java
webClient.get()
        .uri("https://api.example.com")
        .retrieve()
        .bodyToMono(String.class);
```

底层大概是：

```text
发起 socket 请求
  ↓
注册到 event loop / selector
  ↓
当前线程不等待结果，直接释放
  ↓
网络可读/可写时，Netty 收到事件
  ↓
触发回调，推进 Mono/Flux 后续逻辑
```

阻塞调用示例：

```java
User user = userMapper.selectById(id);
```

即使写在 WebFlux 代码里，它还是阻塞的。WebFlux 不会自动识别并拯救它。

如果必须在 WebFlux 中调用阻塞 IO，要手动切到专门线程池：

```java
public Mono<User> getUser(Long id) {
    return Mono.fromCallable(() -> userMapper.selectById(id))
            .subscribeOn(Schedulers.boundedElastic());
}
```

这表示：

```text
把阻塞任务丢到 boundedElastic 线程池
不要占用 event-loop 线程
```

一句话：**Reactive 不是发现阻塞后自动切线程，而是一开始就要使用非阻塞 API；如果用了阻塞 API，需要显式隔离到专门线程池。**

## 11. 非阻塞 HTTP 响应靠 HTTP 特殊标志吗

结论：**不是靠 HTTP 响应里带特殊标志告诉 WebFlux 可以订阅/返回了。**

分两层看。

### 网络层

WebFlux 常用 Reactor Netty，底层用 Java NIO / Netty event loop。

```text
HTTP 请求进来
  ↓
Netty 解析 HTTP
  ↓
Spring WebFlux 找到 Handler
  ↓
Handler 返回 Mono/Flux
  ↓
WebFlux 订阅这个 Mono/Flux
  ↓
有数据时写 HTTP Response
  ↓
数据没准备好时，不阻塞线程
```

HTTP 看到的仍然是普通响应：

```http
HTTP/1.1 200 OK
Content-Type: application/json
```

或者流式响应：

```http
HTTP/1.1 200 OK
Content-Type: text/event-stream
```

其中 `text/event-stream` 是告诉客户端这是 SSE 流，不是告诉 WebFlux 要订阅。

### 应用层

WebFlux 识别异步结果主要靠 Controller/Handler 的返回类型。

```java
@GetMapping("/user")
public Mono<User> getUser() {
    return userService.getUser();
}
```

这里 `Mono<User>` 本身就是信号：这个结果现在可能还没有，框架需要订阅它，等有结果再写响应。

流式响应：

```java
@GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public Flux<Event> events() {
    return eventService.stream();
}
```

这里：

- `Flux<Event>` 表示多个异步数据。
- `text/event-stream` 表示把多个数据按 SSE 格式写给客户端。

一句话：**HTTP 层只是承载最终响应；真正的订阅和非阻塞发生在 WebFlux/Reactor/Netty 内部。**

## 12. JDBC 不用 MyBatis 能不能实现非阻塞式响应

要区分两种非阻塞。

### Web 响应不阻塞 event-loop

可以做到。例如把 JDBC 调用放到专门线程池：

```java
@GetMapping("/user/{id}")
public Mono<User> getUser(@PathVariable Long id) {
    return Mono.fromCallable(() -> {
        try (Connection conn = dataSource.getConnection()) {
            return queryUser(conn, id);
        }
    }).subscribeOn(Schedulers.boundedElastic());
}
```

这表示：

```text
event-loop 线程不等 JDBC
JDBC 查询被丢到 boundedElastic 线程池
查询结束后再把结果写回 HTTP 响应
```

但这不是数据库 IO 本身非阻塞。

### 数据库 IO 本身非阻塞

JDBC API 本质是同步阻塞：

```java
ResultSet rs = statement.executeQuery(sql);
```

这行代码会等待数据库返回结果。等待期间，执行它的线程会被占用。

不用 MyBatis 也一样，因为 MyBatis 底层也是 JDBC。去掉 MyBatis 只是少了一层 Mapper 封装，不会把 JDBC 变成非阻塞。

真正的非阻塞数据库访问通常使用：

- R2DBC PostgreSQL
- R2DBC MySQL
- Reactive MongoDB Driver
- Reactive Redis Driver

一句话：**不用 MyBatis，JDBC 也不能天然变成真正非阻塞数据库 IO；只能通过线程池或虚拟线程隔离阻塞。真正 reactive database IO 要用非阻塞驱动。**

## 13. 数据库访问是不是 HTTP 连接

结论：**JDBC 访问数据库通常不是 HTTP 连接。**

大多数关系型数据库连接是：

```text
应用程序
  → TCP socket
  → 数据库私有协议
  → MySQL / PostgreSQL / Oracle / SQL Server
```

例如：

- MySQL 使用 MySQL wire protocol。
- PostgreSQL 使用 PostgreSQL frontend/backend protocol。
- Oracle、SQL Server 也有自己的数据库协议。

除非访问的是某些数据库的 HTTP API，例如 Elasticsearch、ClickHouse HTTP interface、某些云数据库 Data API，那才是 HTTP。

如果自己实现非 JDBC 的数据库客户端：

- 用阻塞 socket：还是阻塞。
- 用 Java NIO / Netty / async socket：客户端线程可以不阻塞。
- 但连接在查询期间通常仍然被占用。
- 数据库服务端执行 SQL 仍然耗时。
- 协议解析、认证、事务、结果集、错误处理都要自己实现。

重要区别：

```text
阻塞 JDBC：
线程坐在那里等数据库返回

非阻塞 DB Client：
线程把请求发出去就走，数据库返回时再回来处理
```

但非阻塞不等于一个连接可以无限并发。多数关系型数据库连接通常仍然偏向一个连接同一时间处理一个查询，除非协议和驱动明确支持 pipelining/multiplexing。

一句话：**非阻塞不是数据库连接天然属性，而是客户端驱动实现方式。**

## 14. TCP 连接有没有非阻塞式

结论：**TCP 连接可以用非阻塞方式操作。**

严格说，TCP 协议本身不分阻塞/非阻塞。阻塞还是非阻塞由操作系统 socket API 和应用程序使用方式决定。

阻塞式 TCP：

```java
Socket socket = new Socket("host", 5432);
InputStream in = socket.getInputStream();

int n = in.read(buffer); // 没数据时，当前线程阻塞
```

非阻塞式 TCP：

```java
SocketChannel channel = SocketChannel.open();
channel.configureBlocking(false);
channel.connect(address);

int n = channel.read(buffer); // 没数据时立即返回，不阻塞线程
```

通常配合 Selector：

```text
SocketChannel 注册到 Selector
  ↓
线程等待一批 socket 事件
  ↓
某个连接可读 / 可写 / 已连接
  ↓
处理对应事件
  ↓
继续处理其他连接
```

Netty、Reactor Netty、WebFlux、R2DBC 这类技术底层就使用非阻塞 TCP socket + 事件循环来处理高并发 IO。

一句话：**TCP 可以用非阻塞 socket 操作；非阻塞表示应用线程不会傻等 socket 数据。**

## 15. HTTP 是基于 TCP 还是 IP

一般 HTTP 是基于 TCP 实现的，而 TCP 基于 IP。

典型层次：

```text
HTTP
  ↓
TCP
  ↓
IP
  ↓
以太网 / Wi-Fi
```

HTTPS：

```text
HTTP
  ↓
TLS
  ↓
TCP
  ↓
IP
```

也就是：

```text
HTTPS = HTTP + TLS + TCP + IP
```

例外是 HTTP/3：

| 协议 | 底层 |
|---|---|
| HTTP/1.1 | TCP/IP |
| HTTP/2 | TCP/IP |
| HTTPS | TLS + TCP/IP |
| HTTP/3 | QUIC + UDP/IP |

一句话：**日常 Spring Boot 和浏览器访问的大多数 HTTP/1.1、HTTP/2 服务都基于 TCP/IP；HTTP/3 基于 QUIC/UDP/IP。**

## 16. HTTP 层有没有非阻塞写法

有。HTTP 层可以有非阻塞实现，而且真实项目里一般不会直接写 `SocketChannel`。

可以分层理解：

```text
SocketChannel / Selector
  ↓
Netty / Reactor Netty / Undertow / Jetty
  ↓
WebClient / WebFlux / Async HTTP Client
```

HTTP 虽然基于 TCP，但 HTTP 实现还要处理很多事：

- 连接建立。
- TLS 握手。
- HTTP 请求编码。
- HTTP 响应解析。
- Header 解析。
- chunked body。
- keep-alive。
- 连接复用。
- HTTP/2 multiplexing。
- 超时、重试、背压。
- SSE / streaming body。

所以一般不会自己用 `SocketChannel` 拼 HTTP 报文，而是用成熟库。

服务端非阻塞 HTTP：

```java
@GetMapping("/events")
public Flux<String> events() {
    return Flux.interval(Duration.ofSeconds(1))
            .map(i -> "event-" + i);
}
```

客户端非阻塞 HTTP：

```java
Mono<String> result = webClient.get()
        .uri("https://example.com")
        .retrieve()
        .bodyToMono(String.class);
```

Java 11+ 异步 HTTP Client：

```java
HttpClient client = HttpClient.newHttpClient();

CompletableFuture<String> future = client.sendAsync(
        HttpRequest.newBuilder(URI.create("https://example.com")).build(),
        HttpResponse.BodyHandlers.ofString()
).thenApply(HttpResponse::body);
```

常见非阻塞 HTTP 工具：

| 场景 | 工具 |
|---|---|
| Spring 服务端 | Spring WebFlux |
| Spring 客户端 | WebClient |
| Netty 原生 | Netty / Reactor Netty |
| Java 标准库 | `HttpClient#sendAsync` |
| 其他客户端 | AsyncHttpClient、Vert.x WebClient |

一句话：**可以不用直接写 SocketChannel。用 WebFlux、WebClient、Reactor Netty、Java HttpClient#sendAsync，本质上就是在用封装好的非阻塞 HTTP。**

## 17. Java HttpClient#sendAsync 会注册到 WebFlux event loop 吗

结论：**不会自动注册到 WebFlux / Reactor Netty 的 event loop。**

JDK 自己的异步 HTTP Client 有自己的异步 IO / selector / executor。

大致是：

```text
JDK HttpClient
  ↓
自己的异步 IO / selector / executor
  ↓
CompletableFuture 完成
```

WebFlux 常见链路是：

```text
Reactor Netty event loop
  ↓
Mono / Flux
  ↓
WebFlux response write
```

两套不是同一个 event loop。

在 WebFlux 里可以接住 `CompletableFuture`：

```java
@GetMapping("/demo")
public Mono<String> demo() {
    CompletableFuture<String> future = client.sendAsync(
            HttpRequest.newBuilder(URI.create("https://example.com")).build(),
            HttpResponse.BodyHandlers.ofString()
    ).thenApply(HttpResponse::body);

    return Mono.fromFuture(future);
}
```

这个写法不会阻塞 WebFlux event-loop。WebFlux 会订阅 `Mono`，等 `CompletableFuture` 完成后再写响应。

但不要这样写：

```java
@GetMapping("/demo")
public String demo() {
    return client.sendAsync(request, BodyHandlers.ofString())
            .thenApply(HttpResponse::body)
            .join(); // 阻塞当前线程
}
```

如果这段跑在 WebFlux event-loop 上，`.join()` 会阻塞 event-loop。

如果想和 WebFlux 更自然集成，优先用 `WebClient`：

```java
@GetMapping("/demo")
public Mono<String> demo() {
    return webClient.get()
            .uri("https://example.com")
            .retrieve()
            .bodyToMono(String.class);
}
```

一句话：**HttpClient#sendAsync 是异步非阻塞风格，但不是 WebFlux event-loop 的一部分；WebFlux 可以通过 Mono.fromFuture 接住它。**

## 18. 总结心法

几个关键判断：

- **SSE 不是 MCP 特有的**，它是通用 Web 推送机制。
- **Streamable HTTP 是 MCP 标准 transport mechanism**，底层基于 HTTP POST/GET 和可选 SSE。
- **WebMVC/WebFlux 都属于 Web 层框架**，协议业务可以一样，底层请求处理模型不同。
- **Spring MVC 绑定 Servlet 模型**，常见底层是 Tomcat/Jetty/Undertow。
- **WebFlux 常用 Reactor Netty**，但 WebFlux 不只绑定 Netty，Netty 也不只服务于 WebFlux。
- **Servlet 是 request-per-thread 的阻塞思路**。
- **Reactive 是 event-loop + 非阻塞 IO + Publisher 的异步思路**。
- **Reactive 不会自动识别阻塞并切线程**，需要使用非阻塞 API，或显式用 boundedElastic 隔离阻塞调用。
- **JDBC 本质是阻塞 API**，不用 MyBatis 也不会天然变非阻塞。
- **TCP/HTTP 都可以有非阻塞实现**，但非阻塞是由 socket/框架/客户端实现方式决定的，不是协议报文里加一个特殊标志。

一句最终版：

> 非阻塞不是协议本身的魔法，而是运行时、驱动、socket API、事件循环和应用返回模型共同组成的一套执行方式。
