<script setup>
import { nextTick, onBeforeUnmount, ref } from "vue";
import { createSseUrl } from "../api/http";

const props = defineProps({
  appConfig: {
    type: Object,
    required: true,
  },
});

const emit = defineEmits(["auth-expired"]);

const inputText = ref("");
const messages = ref([
  {
    role: "assistant",
    content: `你好，我是${props.appConfig.title}。把你想聊的事交给我，我们慢慢梳理。`,
  },
]);
const isStreaming = ref(false);
const streamError = ref("");
const messageListRef = ref(null);
const pendingPlanReview = ref(null);
const reviewFeedback = ref("");
const pendingEvalReview = ref(null);
const evalFeedback = ref("");
let eventSource = null;
let activeTrace = null;

function nowMs() {
  return Math.round(performance.now());
}

function createTraceId() {
  if (window.crypto?.randomUUID) {
    return window.crypto.randomUUID();
  }

  return `sse-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function logSse(event, extra = {}) {
  if (!activeTrace) {
    return;
  }

  const elapsedMs = nowMs() - activeTrace.startedAt;
  console.info("[sse:manus]", {
    event,
    traceId: activeTrace.traceId,
    elapsedMs,
    chunkCount: activeTrace.chunkCount,
    ...extra,
  });
}

function scrollToBottom() {
  nextTick(() => {
    const el = messageListRef.value;
    if (el) {
      el.scrollTop = el.scrollHeight;
    }
  });
}

function resizeReviewTextarea(event) {
  const textarea = event.target;
  textarea.style.height = "auto";
  textarea.style.height = `${Math.min(textarea.scrollHeight, 180)}px`;
}

function closeStream() {
  if (eventSource) {
    logSse("close");
    eventSource.close();
    eventSource = null;
  }
}

function appendAssistantChunk(chunk) {
  const structuredEvent = parseStructuredEvent(chunk);
  if (structuredEvent?.type === "PLAN_REVIEW_REQUIRED") {
    appendPlanReview(structuredEvent);
    return;
  }
  if (structuredEvent?.type === "EVALUATION_REVIEW_REQUIRED") {
    appendEvaluationReview(structuredEvent);
    return;
  }

  const content = normalizeChunk(chunk);

  if (props.appConfig.key === "manus") {
    const lastMessage = messages.value[messages.value.length - 1];
    if (lastMessage?.streaming) {
      lastMessage.streaming = false;
    }

    messages.value.push({
      role: "assistant",
      content,
      kind: isStepMessage(content) ? "step" : "answer",
      streaming: true,
    });
    scrollToBottom();
    return;
  }

  const lastMessage = messages.value[messages.value.length - 1];

  if (lastMessage?.role === "assistant" && lastMessage.streaming) {
    lastMessage.content += content;
  } else {
    messages.value.push({
      role: "assistant",
      content,
      streaming: true,
    });
  }

  scrollToBottom();
}

function parseStructuredEvent(chunk) {
  if (!chunk || !chunk.trim().startsWith("{")) {
    return null;
  }

  try {
    return JSON.parse(chunk);
  } catch (error) {
    return null;
  }
}

function appendPlanReview(event) {
  finishAssistantMessage();
  pendingPlanReview.value = event;
  reviewFeedback.value = "";
  messages.value.push({
    role: "assistant",
    content: event.reason ? `规划需要确认：${event.reason}` : "规划需要确认",
    kind: "review",
    review: event,
    streaming: false,
  });
  scrollToBottom();
}

function appendEvaluationReview(event) {
  finishAssistantMessage();
  pendingEvalReview.value = event;
  evalFeedback.value = "";
  messages.value.push({
    role: "assistant",
    content: event.evaluationMessage || "评估未通过",
    kind: "eval-review",
    evalReview: event,
    streaming: false,
  });
  scrollToBottom();
}

function finishAssistantMessage() {
  messages.value.forEach((message) => {
    message.streaming = false;
  });
}

function normalizeChunk(chunk) {
  if (!chunk) {
    return "";
  }

  return chunk
    .replace(/\\n/g, "\n")
    .replace(/\\"/g, '"')
    .replace(/\\\\/g, "\\");
}

function isStepMessage(content) {
  return /^Step\s+\d+:\s*工具\s+/i.test(content) || /^工具\s+.+已完成/.test(content);
}

function sendMessage() {
  const message = inputText.value.trim();
  if (!message || isStreaming.value || pendingPlanReview.value) {
    return;
  }

  closeStream();
  streamError.value = "";
  inputText.value = "";
  isStreaming.value = true;
  activeTrace = {
    traceId: createTraceId(),
    startedAt: nowMs(),
    openedAt: null,
    firstChunkAt: null,
    chunkCount: 0,
  };

  messages.value.push({
    role: "user",
    content: message,
  });
  scrollToBottom();

  const sseUrl = createSseUrl(props.appConfig.endpoint, {
    message,
    clientTraceId: activeTrace.traceId,
  });
  logSse("start", {
    endpoint: props.appConfig.endpoint,
    messageLength: message.length,
  });

  eventSource = new EventSource(sseUrl, {
    withCredentials: true,
  });

  eventSource.onopen = () => {
    activeTrace.openedAt = nowMs();
    logSse("open", {
      connectMs: activeTrace.openedAt - activeTrace.startedAt,
    });
  };

  eventSource.onmessage = (event) => {
    if (event.data === "[DONE]") {
      logSse("done", {
        totalMs: nowMs() - activeTrace.startedAt,
      });
      closeStream();
      finishAssistantMessage();
      isStreaming.value = false;
      activeTrace = null;
      return;
    }

    activeTrace.chunkCount += 1;
    if (!activeTrace.firstChunkAt) {
      activeTrace.firstChunkAt = nowMs();
      logSse("first-chunk", {
        firstChunkMs: activeTrace.firstChunkAt - activeTrace.startedAt,
        openToFirstChunkMs: activeTrace.openedAt
          ? activeTrace.firstChunkAt - activeTrace.openedAt
          : null,
        chunkLength: event.data.length,
      });
    } else {
      logSse("chunk", {
        chunkLength: event.data.length,
      });
    }

    appendAssistantChunk(event.data);
  };

  eventSource.onerror = () => {
    logSse("error", {
      totalMs: activeTrace ? nowMs() - activeTrace.startedAt : null,
    });
    closeStream();
    finishAssistantMessage();
    isStreaming.value = false;
    activeTrace = null;

    streamError.value = "连接中断，请稍后重试。";
  };
}

function submitPlanReview(action) {
  const review = pendingPlanReview.value;
  if (!review || isStreaming.value) {
    return;
  }

  const feedback = reviewFeedback.value.trim();
  if (action === "ADJUST" && !feedback) {
    streamError.value = "请输入你的想法，来调整计划。";
    return;
  }

  closeStream();
  streamError.value = "";
  isStreaming.value = true;
  activeTrace = {
    traceId: createTraceId(),
    startedAt: nowMs(),
    openedAt: null,
    firstChunkAt: null,
    chunkCount: 0,
  };

  messages.value.push({
    role: "user",
    content:
      action === "APPROVE"
        ? "是，按照计划执行"
        : action === "REJECT"
          ? "否"
          : feedback,
  });
  pendingPlanReview.value = null;
  reviewFeedback.value = "";
  scrollToBottom();

  const sseUrl = createSseUrl("/ai/manus/review", {
    taskId: review.taskId,
    action,
    feedback,
    clientTraceId: activeTrace.traceId,
  });
  logSse("review-start", {
    endpoint: "/ai/manus/review",
    action,
    taskId: review.taskId,
  });

  eventSource = new EventSource(sseUrl, {
    withCredentials: true,
  });

  eventSource.onopen = () => {
    activeTrace.openedAt = nowMs();
    logSse("open", {
      connectMs: activeTrace.openedAt - activeTrace.startedAt,
    });
  };

  eventSource.onmessage = (event) => {
    if (event.data === "[DONE]") {
      logSse("done", {
        totalMs: nowMs() - activeTrace.startedAt,
      });
      closeStream();
      finishAssistantMessage();
      isStreaming.value = false;
      activeTrace = null;
      return;
    }

    activeTrace.chunkCount += 1;
    appendAssistantChunk(event.data);
  };

  eventSource.onerror = () => {
    logSse("error", {
      totalMs: activeTrace ? nowMs() - activeTrace.startedAt : null,
    });
    closeStream();
    finishAssistantMessage();
    isStreaming.value = false;
    activeTrace = null;
    streamError.value = "连接中断，请稍后重试。";
  };
}

function submitEvaluationReview(action) {
  const review = pendingEvalReview.value;
  if (!review || isStreaming.value) {
    return;
  }

  const feedback = evalFeedback.value.trim();
  if (action === "FEEDBACK" && !feedback) {
    streamError.value = "请输入你的反馈意见，以便重新评估。";
    return;
  }

  closeStream();
  streamError.value = "";
  isStreaming.value = true;
  activeTrace = {
    traceId: createTraceId(),
    startedAt: nowMs(),
    openedAt: null,
    firstChunkAt: null,
    chunkCount: 0,
  };

  const actionMap = {
    APPROVE_ADJUST: "APPROVE",
    REJECT_ADJUST: "REJECT",
    FEEDBACK: "ADJUST",
  };
  const mappedAction = actionMap[action] || action;

  messages.value.push({
    role: "user",
    content:
      action === "APPROVE_ADJUST"
        ? "按调整方向重新规划"
        : action === "REJECT_ADJUST"
          ? "不再调整，直接生成结果"
          : feedback,
  });
  pendingEvalReview.value = null;
  evalFeedback.value = "";
  scrollToBottom();

  const sseUrl = createSseUrl("/ai/manus/review", {
    taskId: review.taskId,
    action: mappedAction,
    feedback,
    clientTraceId: activeTrace.traceId,
  });
  logSse("eval-review-start", {
    endpoint: "/ai/manus/review",
    action: mappedAction,
    taskId: review.taskId,
  });

  eventSource = new EventSource(sseUrl, {
    withCredentials: true,
  });

  eventSource.onopen = () => {
    activeTrace.openedAt = nowMs();
    logSse("open", {
      connectMs: activeTrace.openedAt - activeTrace.startedAt,
    });
  };

  eventSource.onmessage = (event) => {
    if (event.data === "[DONE]") {
      logSse("done", {
        totalMs: nowMs() - activeTrace.startedAt,
      });
      closeStream();
      finishAssistantMessage();
      isStreaming.value = false;
      activeTrace = null;
      return;
    }

    activeTrace.chunkCount += 1;
    appendAssistantChunk(event.data);
  };

  eventSource.onerror = () => {
    logSse("error", {
      totalMs: activeTrace ? nowMs() - activeTrace.startedAt : null,
    });
    closeStream();
    finishAssistantMessage();
    isStreaming.value = false;
    activeTrace = null;
    streamError.value = "连接中断，请稍后重试。";
  };
}

function stopStreaming() {
  logSse("stop", {
    totalMs: activeTrace ? nowMs() - activeTrace.startedAt : null,
  });
  closeStream();
  finishAssistantMessage();
  isStreaming.value = false;
  activeTrace = null;
}

onBeforeUnmount(closeStream);
</script>

<template>
  <div class="chat-page" :style="{ '--accent': appConfig.accent }">
    <header class="chat-header">
      <div>
        <p>{{ appConfig.subtitle }}</p>
        <h2>
          <span aria-hidden="true">{{ appConfig.glyph }}</span>
          {{ appConfig.title }}
        </h2>
      </div>
      <span class="chat-id">已使用账号身份保存上下文</span>
    </header>

    <div ref="messageListRef" class="message-list">
      <article
        v-for="(message, index) in messages"
        :key="index"
        class="message-row"
        :class="[message.role, message.kind]"
      >
        <div class="bubble">
          <template v-if="message.kind === 'review'">
            <p>{{ message.content }}</p>
            <ol class="plan-review-list">
              <li v-for="step in message.review.plan" :key="step.index">
                <span>{{ step.index }}.</span>
                {{ step.goal }}
              </li>
            </ol>
            <div v-if="pendingPlanReview?.taskId === message.review.taskId" class="plan-review-actions">
              <button type="button" class="review-option primary" @click="submitPlanReview('APPROVE')">
                <span>1</span>
                是，按照计划执行
              </button>
              <button type="button" class="review-option secondary" @click="submitPlanReview('REJECT')">
                <span>2</span>
                否
              </button>
              <div class="review-option adjust">
                <div class="review-option-label">
                  <span>3</span>
                </div>
                <div class="review-adjust-input">
                  <textarea
                    v-model="reviewFeedback"
                    rows="1"
                    @input="resizeReviewTextarea"
                    placeholder="请输入你的想法，来调整计划"
                  ></textarea>
                  <button type="button" aria-label="提交调整" @click="submitPlanReview('ADJUST')">→</button>
                </div>
              </div>
            </div>
          </template>
          <template v-else-if="message.kind === 'eval-review'">
            <p>{{ message.content }}</p>
            <div v-if="message.evalReview.adjustDirection" class="eval-adjust-direction">
              <strong>建议调整方向：</strong>
              <p>{{ message.evalReview.adjustDirection }}</p>
            </div>
            <div v-if="message.evalReview.progress" class="eval-progress">
              <strong>执行进度：</strong>
              <span>共 {{ message.evalReview.progress.totalSteps }} 步，已完成 {{ message.evalReview.progress.completedSteps }} 步（成功 {{ message.evalReview.progress.successSteps }} / 失败 {{ message.evalReview.progress.failedSteps }}）</span>
            </div>
            <details v-if="message.evalReview.executionRecords?.length">
              <summary>查看执行记录详情</summary>
              <ul class="plan-review-list">
                <li v-for="record in message.evalReview.executionRecords" :key="record.stepIndex">
                  <span>{{ record.stepIndex }}.</span>
                  {{ record.goal }} - {{ record.result }}
                </li>
              </ul>
            </details>
            <div v-if="pendingEvalReview?.taskId === message.evalReview.taskId" class="plan-review-actions">
              <button type="button" class="review-option primary" @click="submitEvaluationReview('APPROVE_ADJUST')">
                <span>1</span>
                按调整方向重新规划
              </button>
              <button type="button" class="review-option secondary" @click="submitEvaluationReview('REJECT_ADJUST')">
                <span>2</span>
                不再调整，直接生成结果
              </button>
              <div class="review-option adjust">
                <div class="review-option-label">
                  <span>3</span>
                  给出参考意见，重新评估
                </div>
                <div class="review-adjust-input">
                  <textarea
                    v-model="evalFeedback"
                    rows="1"
                    @input="resizeReviewTextarea"
                    placeholder="输入你的反馈意见..."
                  ></textarea>
                  <button type="button" aria-label="提交反馈" @click="submitEvaluationReview('FEEDBACK')">→</button>
                </div>
              </div>
            </div>
          </template>
          <p v-else>{{ message.content }}</p>
          <span v-if="message.streaming" class="cursor"></span>
        </div>
      </article>
    </div>

    <p v-if="streamError" class="stream-error">{{ streamError }}</p>

    <form class="chat-input" @submit.prevent="sendMessage">
      <textarea
        v-model="inputText"
        rows="1"
        placeholder="写下此刻最想整理的一句话..."
        @keydown.enter.exact.prevent="sendMessage"
      ></textarea>
      <button v-if="!isStreaming" type="submit" :disabled="!inputText.trim()" title="发送">→</button>
      <button v-else type="button" class="secondary" title="停止" @click="stopStreaming">×</button>
    </form>
  </div>
</template>
