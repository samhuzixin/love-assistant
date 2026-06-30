<script setup>
import { computed, reactive } from "vue";

const props = defineProps({
  mode: {
    type: String,
    required: true,
  },
  error: {
    type: String,
    default: "",
  },
});

const emit = defineEmits(["submit", "switch-mode"]);

const form = reactive({
  username: "",
  password: "",
});

const isRegister = computed(() => props.mode === "register");

function submit() {
  emit("submit", {
    mode: props.mode,
    username: form.username.trim(),
    password: form.password,
  });
}
</script>

<template>
  <div class="auth-view">
    <section class="auth-panel">
      <p class="eyebrow">{{ isRegister ? "Create account" : "Welcome back" }}</p>
      <h2>{{ isRegister ? "注册恋爱助手" : "登录恋爱助手" }}</h2>

      <form class="auth-form" @submit.prevent="submit">
        <label>
          <span>账号</span>
          <input v-model="form.username" autocomplete="username" minlength="3" maxlength="64" required />
        </label>
        <label>
          <span>密码</span>
          <input
            v-model="form.password"
            autocomplete="current-password"
            type="password"
            minlength="6"
            maxlength="128"
            required
          />
        </label>
        <p v-if="error" class="auth-error">{{ error }}</p>
        <button type="submit">{{ isRegister ? "注册并登录" : "登录" }}</button>
      </form>

      <p class="auth-switch">
        <span>{{ isRegister ? "已有账号？" : "还没有账号？" }}</span>
        <button type="button" @click="$emit('switch-mode', isRegister ? 'login' : 'register')">
          {{ isRegister ? "去登录" : "需要注册" }}
        </button>
      </p>
    </section>
  </div>
</template>
