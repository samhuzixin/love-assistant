# Love Assistant (恋爱助手)

> 基于 **Spring AI + Java 21** 的企业级 AI 智能体应用，融合 RAG 知识检索与 Agentic Workflow 的恋爱心理咨询助手。

[![Java](https://img.shields.io/badge/Java-21-orange)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.14-brightgreen)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring_AI-1.1.2-blue)](https://spring.io/projects/spring-ai)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

线上地址：**[https://www.love-assistant.xyz](https://www.love-assistant.xyz)**

---

## 目录

- [项目简介](#项目简介)
- [系统架构](#系统架构)
- [技术栈](#技术栈)
- [核心设计](#核心设计)
  - [1. 分层 Agent 架构](#1-分层-agent-架构)
  - [2. Plan-Act 多智能体编排引擎](#2-plan-act-多智能体编排引擎)
  - [3. 工具权限隔离设计](#3-工具权限隔离设计)
  - [4. 多层上下文管理](#4-多层上下文管理)
  - [5. RAG 检索增强生成](#5-rag-检索增强生成)
  - [6. CodeAct 沙箱执行](#6-codeact-沙箱执行)
  - [7. MCP 协议工具集成](#7-mcp-协议工具集成)
  - [8. 可观测性与异常治理](#8-可观测性与异常治理)
- [快速开始](#快速开始)
- [项目结构](#项目结构)
- [技术亮点总结](#技术亮点总结)

---

## 项目简介

Love Assistant 是一个独立开发的企业级智能体项目，包含两大产品功能：

| 功能 | 说明 |
|------|------|
| **情感问答助手** | 基于恋爱心理学私有知识库构建的 RAG 智能问答系统，支持单身/恋爱/已婚三种情感状态的知识检索 |
| **Manus 超级智能体** | 借鉴 OpenManus 理念构建的 Agentic Workflow，具备计划-执行-评估的全自动闭环能力 |

技术特点：**Agent 分层架构 + 工具权限物理隔离 + 计划审核人机协作 + 多级上下文压缩 + 全链路可观测**

---

## 系统架构

```
+------------------------------------------------------------------+
|                         Frontend (Vue 3)                           |
|                    SSE Streaming / REST API                        |
+------------------------------------------------------------------+
|                              |                                     |
|                     Spring Boot 3.5.14                            |
|                              |                                     |
|  +---------------------------+---------------------------+        |
|  |                    AI Controller                        |        |
|  |   /ai/love_app/chat/*     /ai/manus/chat               |        |
|  |   /ai/manus/review        (plan review)                |        |
|  +---------------------------+---------------------------+        |
|              |                             |                       |
|  +-----------+-----------+    +------------+------------+        |
|  |     LoveApp            |    |    Manus (编排引擎)      |        |
|  |  - ChatClient          |    |                        |        |
|  |  - RAG Advisor         |    |  +------------------+  |        |
|  |  - ChatMemory          |    |  |  PlannerAgent    |  |        |
|  |  - 情感状态识别         |    |  |  任务拆解/动态重规划 |  |        |
|  +-----------+-----------+    |  +------------------+  |        |
|              |                 |  +------------------+  |        |
|              |                 |  |  ToolCallAgent   |  |        |
|              |                 |  |  think() + act()  |  |        |
|              |                 |  +------------------+  |        |
|              |                 |  +------------------+  |        |
|              |                 |  | EvaluationAgent  |  |        |
|              |                 |  |  质量裁决+终止控制  |  |        |
|              |                 |  +------------------+  |        |
|              |                 |  +------------------+  |        |
|              |                 |  |FailureReasonAgent|  |        |
|              |                 |  |  失败原因可解释化  |  |        |
|              |                 |  +------------------+  |        |
|              |                 +------------------------+        |
|              |                             |                       |
|  +-----------+---------------------------+-----------+           |
|  |                   Tool Layer                         |           |
|  |  FileOperation | WebSearch | PDF | Terminal | MCP   |           |
|  +---------------------------------------------------+           |
|              |                             |                       |
|  +-----------+-----------+    +------------+------------+        |
|  |   PostgreSQL + pgvector  |    |   CodeAct Sandbox    |        |
|  |   - 对话记忆             |    |   - 终端命令隔离执行   |        |
|  |   - 用户画像             |    |   - 容器化沙箱        |        |
|  |   - 向量存储             |    +---------------------+        |
|  +-------------------------+                                      |
+------------------------------------------------------------------+
```

---

## 技术栈

### 后端

| 类别 | 技术 | 版本 |
|------|------|------|
| 语言 | Java | 21 |
| 框架 | Spring Boot | 3.5.14 |
| AI 框架 | Spring AI + Spring AI Alibaba | 1.1.2 |
| AI 模型 | 阿里云 DashScope (qwen-plus) | - |
| LLM 集成 | LangChain4j DashScope | 1.14.1-beta24 |
| ORM | MyBatis | 3.0.4 |
| 数据库 | PostgreSQL + pgvector | - |
| 工具库 | Hutool | 5.8.37 |
| API 文档 | Knife4j + SpringDoc OpenAPI | 4.4.0 |
| MCP 协议 | Spring AI MCP Client | 1.1.2 |
| PDF 处理 | iText Core | 9.1.0 |
| HTML 解析 | Jsoup | 1.19.1 |
| 部署 | Docker + Docker Compose | - |

### 前端

| 类别 | 技术 |
|------|------|
| 框架 | Vue 3.5 |
| 构建 | Vite 6 |
| HTTP | Axios |
| 渲染 | SSE (Server-Sent Events) |

### MCP Server（独立模块）

| 工具 | 说明 |
|------|------|
| ImageSearchTool | 基于 Pexels API 的图片搜索 |
| 高德地图 MCP | 基于 AMap MCP Server 的地图服务 |

---

## 核心设计

### 1. 分层 Agent 架构

```
BaseAgent (抽象基类)
  |-- 状态机: IDLE -> RUNNING -> FINISHED/ERROR
  |-- 步骤控制: maxSteps 硬上限
  |-- 资源清理: cleanup() 生命周期钩子
  |
  +-- ThinkActAgent (Think-Act 模式)
  |     |-- think(): LLM 推理决策
  |     |-- act():  工具调用执行
  |     |-- step(): 单次 think-act 周期
  |
  +-- ToolCallAgent (工具调用实现)
        |-- 工具调用管理 (ToolCallingManager)
        |-- 参数截断 (适配 qwen-plus 限制)
        |-- 结构化响应摘要
        |-- doTerminate 检测与最终答案生成
```

**设计理念：** 将 LLM 不确定性分层约束。BaseAgent 提供"硬栏杆"（状态机、步骤上限），ThinkActAgent 分离"想"和"做"，ToolCallAgent 统一管理工具调用的边界。

### 2. Plan-Act 多智能体编排引擎

```
用户输入
    |
    v
PlannerAgent (计划智能体)
    |-- 将复杂任务拆解为 3-8 个可执行步骤
    |-- 失败时基于完整进度上下文动态重规划
    |
    v
[Human-in-the-loop 审核]
    |-- APPROVE: 确认执行
    |-- REJECT: 取消任务
    |-- ADJUST: 反馈调整后重新规划
    |
    v
ToolCallAgent (执行智能体)
    |-- 逐步执行，每步记录成功/失败状态
    |-- 失败时触发 PlannerAgent 重规划（上限 3 次）
    |
    v
EvaluationAgent (评估智能体)
    |-- 裁决所有步骤是否满足用户需求
    |-- 通过 -> doTerminate -> 生成最终答案
    |-- 不通过 -> 返回 PlannerAgent 追加计划
```

**关键特性：**
- **ManusTaskSession** 保存计划游标、执行记录、消息上下文，支持审核后恢复执行
- **PlanExecutionRecord** 记录每步的索引、目标、结果、成功/失败和时间戳
- **硬编码重规划上限（3次）** 防止 LLM 死循环

### 3. 工具权限隔离设计

**同一个 doTerminate 工具，不同 Agent 有不同的可见性：**

```java
// 执行 Agent: doTerminate 被物理过滤——只能干活，不能终止
Manus(excludeTerminateTool(allTools))

// 评估 Agent: 只保留 doTerminate——只能裁决，不能干活
new EvaluationAgent(retainTerminateTool(allTools), chatModel)
```

| Agent | 可用的工具 | doTerminate | 能力边界 |
|-------|-----------|-------------|----------|
| ToolCallAgent (执行) | 文件/搜索/PDF/终端/MCP | **不可见** | 只能执行，无权终止 |
| EvaluationAgent (评估) | **仅 doTerminate** | 可见 | 只能裁决，无权执行 |
| Manus (编排) | 不直接调用工具 | 读取标志位 | 决策 FINISHED / REPLAN |

**设计价值：** 将"何时终止"的决策权从 LLM 推理层上移到编排层，物理上防止"既当运动员又当裁判"。

### 4. 多层上下文管理

```
+------------------+     +------------------+     +------------------+
|   ChatMemory     |     |  ManusChatMemory |     |  UserProfile     |
|   (普通对话记忆)   |     |  (任务执行记忆)    |     |  (用户画像)       |
|  PgsqlChatMemory |     |  PostgreSQL 持久化 |     |  PostgreSQL 持久化 |
+------------------+     +------------------+     +------------------+
        |                         |                        |
        v                         v                        v
  会话历史消息              PlanStep 执行记录              个性化偏好/约束
  ToolResponseMessage      成功/失败/未执行状态             跨会话持久化
  过滤（降噪）
        |                         |                        |
        +------------+------------+------------------------+
                     |
                     v
          MemoryCompressor (历史压缩器)
          |-- Token 阈值: 8000
          |-- 保留最近: 10 轮原文
          |-- 早期消息 -> LLM 生成摘要 SystemMessage
          |-- 压缩后回写数据库
```

**关键设计：**
- **读时压缩：** 获取历史消息时按需触发压缩，而非写时同步，避免阻塞写入
- **工具结果降噪：** 过滤 `ToolResponseMessage`，不将工具原始 JSON 存入长期记忆
- **结构化响应摘要：** 对 JSON 类的工具结果做摘要处理，防止上下文污染
- **参数截断保护：** `function arguments` 超过 200 字符做占位截断，避免 qwen-plus HTTP 400
- **用户画像注入：** 每轮对话后从 `PlanExecutionRecord` 提取用户偏好，下次会话作为 `SystemMessage` 注入

### 5. RAG 检索增强生成

```
文档加载                 文本分割              向量化             存储
documents/*.md  ->  MarkdownDocumentReader  ->  EmbeddingModel  ->  PGvector
(单身/恋爱/已婚篇)      按标题水平线分割           1024维向量          HNSW 索引
                        附加 filename/status 元数据              COSINE_DISTANCE
                            |
                            v
                       查询阶段
                   QueryRewriter (查询改写)
                            |
                            v
               RetrievalAugmentationAdvisor
            +-- VectorStoreDocumentRetriever (TopK=3, 相似度阈值 0.6)
            +-- ContextualQueryAugmenter (上下文注入)
            +-- FilterExpression (按 status=单身/恋爱/已婚 过滤)
```

**技术细节：**
- 使用 `MarkdownDocumentReader` 解析知识库文档，按水平线（`---`）分割，提取元数据
- 从文件名自动提取情感状态标签（单身/恋爱/已婚），用于检索时过滤
- `QueryRewriter` 对用户问题做查询改写，提升召回准确性
- 元数据过滤 + 关键词检测双重路由，精确匹配用户当前情感状态

### 6. CodeAct 沙箱执行

```java
// 接口抽象，隔离具体实现
public interface CodeActSandboxClient {
    CodeActSandboxResult execute(String command);
}

// HTTP 实现，将命令发送到容器化沙箱
HttpCodeActSandboxClient -> [Docker Sandbox Container]
```

**设计原则：**
- **环境变量驱动配置：** `CODEACT_SANDBOX_EXECUTE_URL`、`CODEACT_SANDBOX_API_KEY` 通过配置注入，与代码解耦
- **结构化返回：** `CodeActSandboxResult(exitCode, stdout, stderr)` 统一封装执行结果
- **安全隔离：** 终端命令不直接在宿主机执行，全部转发到沙箱容器

### 7. MCP 协议工具集成

```
+---------------------------+     +---------------------------+
|  Main Application (8123)   |     |  MCP Server (8127)         |
|                           |     |                           |
|  ToolRegistration         |     |  ToolRegistration         |
|  +-- 自定义工具 (7个)       |     |  +-- ImageSearchTool       |
|  +-- MCP 工具 (动态注册)    |<--->|  +-- AMap Maps (stdio)    |
|                           | SSE |                           |
+---------------------------+     +---------------------------+
```

- 自定义工具：`FileOperationTool`、`WebSearchTool`、`WebScrapingTool`、`ResourceDownloadTool`、`TerminalOperationTool`、`PDFGenerationTool`、`TerminateTool`
- MCP 工具：通过 `spring-ai-starter-mcp-client` 动态发现和注册 MCP 服务端工具
- 双通道传输：Stdio（高德地图 MCP） + SSE（图片搜索 MCP Server）

### 8. 可观测性与异常治理

```
请求入口                SSE 流式链路               异常处理
+-------------+      +---------------------+    +-----------------------+
| clientTraceId| ---> | traceId (后端透传)    |    | CompletionException   |
| (前端生成)    |      |                      |    | -> unwrap root cause  |
+-------------+      | firstSseSent (首包)   |    | -> BusinessException  |
                     | eventCount (事件计数)  |    | -> 用户安全错误信息    |
                     | step-start/step-done  |    +-----------------------+
                     | plan-created          |
                     | totalMs/stepMs        |    +-----------------------+
                     +---------------------+    | FailureReasonAgent    |
                                                 | 内部失败细节           |
                                                 | -> 可解释的简短原因     |
                                                 +-----------------------+
```

- **traceId 全链路追踪：** 前端 `clientTraceId` 透传，每个关键阶段记录时间戳
- **SSE 可观测：** 记录首包延迟、分片计数、各步骤耗时
- **异常根因定位：** 逐层 unwrap `CompletionException`，追溯最底层 `root cause`
- **安全错误输出：** 内部异常不直接暴露，统一转为 `BusinessException` 安全文案
- **FailureReasonAgent：** 将内部堆栈转为可读的简短失败原因，提升重规划时的可解释性

---

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.8+
- PostgreSQL 14+（需安装 pgvector 扩展）
- Node.js 18+（MCP Server 依赖）
- Docker（可选，用于 CodeAct 沙箱）

### 环境变量

| 变量 | 说明 | 默认值 |
|------|------|--------|
| `DASHSCOPE_API_KEY` | 阿里云 DashScope API Key | 必填 |
| `DB_URL` | PostgreSQL 连接地址 | `jdbc:postgresql://localhost:5432/love_assistant` |
| `DB_USERNAME` | 数据库用户名 | `postgres` |
| `DB_PASSWORD` | 数据库密码 | 必填 |
| `JWT_SECRET` | JWT 签名密钥 | 生产环境务必修改 |
| `SEARCH_API_KEY` | Web Search API Key | 可选 |
| `CODEACT_SANDBOX_EXECUTE_URL` | CodeAct 沙箱执行地址 | 可选 |

### 初始化数据库

```bash
# 1. 创建 PostgreSQL 数据库
createdb love_assistant

# 2. 启用 pgvector 扩展
psql love_assistant -c "CREATE EXTENSION IF NOT EXISTS vector;"

# 3. 执行建表脚本
psql love_assistant -f sql/chat_memory_message.sql
psql love_assistant -f sql/manus_message.sql
psql love_assistant -f sql/user_profile.sql
psql love_assistant -f sql/app_user.sql
```

### 启动服务

```bash
# 1. 编译主应用
mvn clean package -DskipTests

# 2. 编译 MCP Server
cd mcp-server && mvn clean package -DskipTests && cd ..

# 3. 启动（后端默认 8123，MCP Server 默认 8127）
java -jar target/love-assistant-0.0.1-SNAPSHOT.jar
```

### Docker 部署

```bash
# 构建并启动
docker compose up -d
```

### 前端开发

```bash
cd frontend
npm install
npm run dev    # Vite 开发服务器
```

---

## 项目结构

```
love-assistant/
├── src/main/java/com/xiaofeng/loveassistant/
│   ├── LoveAssistantApplication.java        # 主启动类
│   ├── app/                                  # Agent 核心层
│   │   ├── BaseAgent.java                   # 抽象基类（状态机/步骤控制）
│   │   ├── ThinkActAgent.java               # Think-Act 模式抽象
│   │   ├── ToolCallAgent.java               # 工具调用实现
│   │   ├── Manus.java                       # 多智能体编排引擎
│   │   ├── PlannerAgent.java                # 计划拆解+重规划
│   │   ├── EvaluationAgent.java             # 质量评估+终止裁决
│   │   ├── FailureReasonAgent.java          # 失败原因可解释化
│   │   ├── PlanStep.java                    # 计划步骤 Record
│   │   ├── PlanExecutionRecord.java         # 执行记录 Record
│   │   ├── LoveApp.java                     # 恋爱问答应用
│   │   ├── MemoryCompressor.java            # 历史记忆压缩器
│   │   ├── ManusChatMemory.java             # Manus 专用记忆
│   │   ├── PgsqlChatMemory.java             # 聊天记忆（Spring AI ChatMemory）
│   │   └── UserProfileExtractor.java        # 用户画像提取
│   ├── auth/                                # 认证授权
│   │   ├── JwtService.java                  # HMAC-SHA256 JWT
│   │   ├── AuthService.java                 # 认证逻辑
│   │   ├── AuthInterceptor.java             # 请求拦截
│   │   ├── AuthContext.java                 # ThreadLocal 上下文
│   │   └── CookieService.java               # Cookie 管理
│   ├── config/                              # Spring 配置
│   │   ├── AiConfig.java                    # AI 多提供方配置
│   │   ├── PgVectorVectorStoreConfig.java   # PGvector 向量存储
│   │   ├── ToolRegistration.java            # 工具统一注册
│   │   ├── CorsConfig.java                  # 跨域配置
│   │   └── AuthWebConfig.java               # 认证相关 Web 配置
│   ├── controller/                          # REST 接口
│   │   ├── AiController.java                # AI 对话接口
│   │   ├── AuthController.java              # 认证接口
│   │   └── HealthController.java            # 健康检查
│   ├── Tool/                                # 自定义工具
│   │   ├── FileOperationTool.java           # 文件操作
│   │   ├── WebSearchTool.java               # 网页搜索
│   │   ├── WebScrapingTool.java             # 网页抓取
│   │   ├── ResourceDownloadTool.java        # 资源下载
│   │   ├── PDFGenerationTool.java           # PDF 生成
│   │   ├── TerminalOperationTool.java       # 终端命令（沙箱）
│   │   └── TerminateTool.java               # 终止信号
│   ├── rag/                                 # RAG 检索增强
│   │   ├── EtlLoader.java                   # 知识库文档加载
│   │   ├── MyTokenTextSplitter.java         # Token 文本分割
│   │   ├── QueryRewriter.java               # 查询改写
│   │   └── LoveAppRagCustomAdvisorFactory.java  # RAG Advisor 工厂
│   ├── advisor/                             # Spring AI Advisor
│   │   ├── MyLoggerAdvisor.java             # 请求/响应日志
│   │   └── ReReadingAdvisor.java            # Re2 推理增强
│   ├── codeact/                             # CodeAct 沙箱
│   │   ├── CodeActSandboxClient.java        # 沙箱接口
│   │   ├── HttpCodeActSandboxClient.java    # HTTP 沙箱实现
│   │   ├── CodeActSandboxResult.java        # 执行结果
│   │   └── CodeActSandboxException.java     # 沙箱异常
│   ├── auth/                                # 认证模块
│   ├── common/                              # 通用工具
│   ├── constant/                            # 常量枚举
│   ├── exception/                           # 异常体系
│   ├── model/                               # PO/DTO 数据模型
│   ├── mapper/                              # MyBatis Mapper
│   └── service/ai/                          # AI 服务策略
├── mcp-server/                              # MCP 服务端模块
│   └── src/main/java/com/xiaofeng/mcpserver/
│       ├── McpServerApplication.java
│       ├── config/ToolRegistration.java
│       └── tool/ImageSearchTool.java
├── frontend/                                # Vue 3 前端
│   └── src/
│       ├── App.vue
│       ├── views/
│       │   ├── HomeView.vue                 # 主页面
│       │   └── AuthView.vue                 # 认证页面
│       └── components/
│           └── ChatRoom.vue                 # 聊天组件
├── sql/                                     # 数据库建表脚本
│   ├── chat_memory_message.sql
│   ├── manus_message.sql
│   ├── user_profile.sql
│   ├── app_user.sql
│   └── vector-store.sql
├── scripts/                                 # 运维脚本
├── docs/                                    # 项目文档
├── pom.xml
└── dockerfile
```

---

## 技术亮点总结

### 框架设计层面

| 亮点 | 说明 |
|------|------|
| **分层 Agent 架构** | BaseAgent -> ThinkActAgent -> ToolCallAgent 三层继承，逐层增加能力边界 |
| **多智能体编排** | PlannerAgent + ToolCallAgent + EvaluationAgent + FailureReasonAgent 组合模式 |
| **工具权限物理隔离** | 执行 Agent 不持有 doTerminate，评估 Agent 仅持有 doTerminate |
| **计划审核人机协作** | SSE 推送结构化审核事件（PLAN_REVIEW_REQUIRED），支持 APPROVE/REJECT/ADJUST |
| **进度驱动重规划** | 步骤级状态机 + 完整上下文注入 + 硬编码重规划上限 |

### 上下文管理层面

| 亮点 | 说明 |
|------|------|
| **三层记忆体系** | 聊天记忆 (ChatMemory) + 任务记忆 (ManusChatMemory) + 用户画像 (UserProfile) |
| **读时历史压缩** | Token 超阈值时 LLM 摘要 + 保留最近 10 轮原文，回写数据库 |
| **工具结果降噪** | 过滤 ToolResponseMessage + 结构化响应摘要 + 参数截断保护 |
| **用户画像跨会话** | 基于 PlanExecutionRecord 提取画像，下次会话作为 SystemMessage 注入 |

### 工程化层面

| 亮点 | 说明 |
|------|------|
| **全链路追踪** | clientTraceId + traceId 双 ID 贯通前后端，每个阶段记录耗时 |
| **SSE 流式架构** | CompletableFuture 异步 + whenComplete 异常兜底 + timeout/completion 双回调 |
| **CodeAct 沙箱** | 终端命令隔离到容器化沙箱执行，配置驱动 |
| **MCP 双通道** | Stdio + SSE 两种传输协议，统一 ToolCallback 数组注册 |
| **Harness 工程** | 最小权限、决策权上移、硬限制+软引导、分层隔离、失败快速暴露 |
| **Docker 一键部署** | 单 Dockerfile 编排主应用 + MCP Server，健康检查等依赖就绪后启动 |

---

## 设计模式应用

| 模式 | 位置 |
|------|------|
| 模板方法 | `BaseAgent.step()` 骨架，子类实现 `think()`/`act()` |
| 策略模式 | `AiProviderStrategy` 接口，多 AI 提供方切换 |
| 责任链 | Spring AI `Advisor` 链（`MyLoggerAdvisor`, `ReReadingAdvisor`, `MessageChatMemoryAdvisor`） |
| 工厂 | `LoveAppRagCustomAdvisorFactory` |
| 建造者 | `ChatClient.builder()`, `PgVectorStore.builder()`, `SseEmitter` |
| 单例 | `AiConfig` 静态实例 |
| 观察者 | `SseEmitter.onTimeout()`, `onCompletion()`, `whenComplete()` |
| 状态机 | `AgentState` 枚举：IDLE -> RUNNING -> FINISHED/ERROR |
| 组合 | `Manus` 内部组合 4 个独立 Agent |
| 代理 | Spring AOP `@Transactional` |

---

> **作者：** 胡子欣 | **联系：** 736897310@qq.com | **GitHub：** [@zixin-huang](https://github.com/zixin-huang)
