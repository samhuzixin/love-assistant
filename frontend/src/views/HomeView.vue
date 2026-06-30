<script setup>
defineProps({
  apps: {
    type: Array,
    required: true,
  },
});

defineEmits(["open"]);
</script>

<template>
  <div class="home-view">
    <section class="home-hero">
      <p class="eyebrow">AI Applications</p>
      <h2>情感小屋，陪你把关系里的事想清楚。</h2>
      <p class="home-copy">
        结合对话记忆、情感知识库与多智能体规划，帮你分析关系状态、整理想法，
        并给出可执行的沟通与行动建议。
      </p>
    </section>

    <div class="app-grid">
      <button
        v-for="app in apps"
        :key="app.key"
        class="app-card"
        type="button"
        :style="{ '--accent': app.accent }"
        @click="$emit('open', app.key)"
      >
        <span class="app-icon" aria-hidden="true">{{ app.glyph }}</span>
        <span class="app-card-main">
          <strong>{{ app.title }}</strong>
          <small>{{ app.subtitle }}</small>
        </span>
        <span class="app-card-action" aria-hidden="true">→</span>
      </button>
    </div>
  </div>
</template>
