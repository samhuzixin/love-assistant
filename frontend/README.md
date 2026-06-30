# AI Chat Frontend

Vue3 + Axios 前端项目，包含应用主页、AI 恋爱大师聊天室和 AI 超级智能体聊天室。

## 启动

```bash
npm install
npm run dev
```

默认访问：

```text
http://localhost:5173
```

后端接口前缀：

```text
http://localhost:8123/api
```

开发环境会把前端的 `/api` 请求代理到本机后端：

```text
http://localhost:8123
```

如果后端不在默认地址，可以在启动前设置：

```bash
VITE_API_PROXY_TARGET=http://localhost:8123 npm run dev
```

## 接口

- AI 恋爱大师：`GET /ai/love_app/chat/sse?message=xxx&chatId=xxx`
- AI 超级智能体：`GET /ai/manus/chat?message=xxx`

两个页面都通过浏览器原生 `EventSource` 接收 SSE 实时内容。
