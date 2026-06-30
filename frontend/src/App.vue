<script setup>
import { computed, onMounted, ref } from "vue";
import { http } from "./api/http";
import ChatRoom from "./components/ChatRoom.vue";
import AuthView from "./views/AuthView.vue";
import HomeView from "./views/HomeView.vue";

const apps = [
  {
    key: "home",
    title: "情感小屋",
    subtitle: "选择一位 AI 伙伴，开始一段轻巧而专注的对话。",
    glyph: "LA",
  },
  {
    key: "love",
    title: "情感助手",
    subtitle: "沟通复盘、关系分析、聊天建议与温柔表达。",
    endpoint: "/ai/love_app/chat/rag/sse",
    requiresAuth: true,
    accent: "#d85c72",
    glyph: "♥",
  },
  {
    key: "manus",
    title: "Manus智能体",
    subtitle: "拆解复杂任务，调用工具，陪你把事情推进。",
    endpoint: "/ai/manus/chat",
    requiresAuth: true,
    accent: "#2f7f8f",
    glyph: "✓",
  },
];

const currentKey = ref("home");
const currentUser = ref(null);
const authChecked = ref(false);
const authMode = ref("login");
const authError = ref("");
const currentApp = computed(() => apps.find((item) => item.key === currentKey.value));

onMounted(loadCurrentUser);

async function loadCurrentUser() {
  try {
    const response = await http.get("/auth/me");
    currentUser.value = response.data.data;
  } catch {
    currentUser.value = null;
  } finally {
    authChecked.value = true;
  }
}

function openApp(key) {
  if (!authChecked.value) return;
  const target = apps.find((item) => item.key === key);
  if (target?.requiresAuth && !currentUser.value) {
    authMode.value = "login";
    currentKey.value = "auth";
    return;
  }
  currentKey.value = key;
}

function showAuth(mode = "login") {
  authMode.value = mode;
  authError.value = "";
  currentKey.value = "auth";
}

async function handleAuthSubmit(payload) {
  authError.value = "";
  try {
    const response = await http.post(`/auth/${payload.mode}`, {
      username: payload.username,
      password: payload.password,
    });
    currentUser.value = response.data.data;
    currentKey.value = "love";
  } catch (error) {
    authError.value = error.response?.data?.message || "认证失败，请检查账号和密码。";
  }
}

async function logout() {
  await http.post("/auth/logout");
  currentUser.value = null;
  currentKey.value = "home";
}
</script>

<template>
  <main class="app-shell">
    <aside class="side-nav" aria-label="应用导航">
      <div class="brand">
        <span class="brand-mark" aria-hidden="true">LA</span>
        <div>
          <h1>情感小屋</h1>
          <p>emotional ai studio</p>
        </div>
      </div>

      <nav class="nav-list">
        <button
          v-for="item in apps"
          :key="item.key"
          class="nav-item"
          :class="{ active: currentKey === item.key }"
          :style="{ '--accent': item.accent || '#7b6651' }"
          type="button"
          @click="openApp(item.key)"
        >
          <span class="nav-indicator" aria-hidden="true">{{ item.glyph }}</span>
          <span>{{ item.title }}</span>
          <small>{{ item.subtitle }}</small>
        </button>
      </nav>

      <div class="account-panel">
        <template v-if="currentUser">
          <span class="account-name">{{ currentUser.username }}</span>
          <button type="button" @click="logout">退出</button>
        </template>
        <template v-else>
          <button type="button" @click="showAuth('login')">登录</button>
        </template>
      </div>
    </aside>

    <section class="content">
      <div v-if="!authChecked" class="loading-view">正在检查登录状态...</div>
      <AuthView
        v-else-if="currentKey === 'auth'"
        :mode="authMode"
        :error="authError"
        @submit="handleAuthSubmit"
        @switch-mode="showAuth"
      />
      <HomeView v-else-if="currentKey === 'home'" :apps="apps.slice(1)" @open="openApp" />
      <ChatRoom v-else :key="currentApp.key" :app-config="currentApp" @auth-expired="showAuth('login')" />
    </section>
  </main>
</template>
