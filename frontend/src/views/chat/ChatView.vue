<script setup lang="ts">
import { SendIcon } from 'tdesign-icons-vue-next'
import { Button, Empty, MessagePlugin, Select, Textarea } from 'tdesign-vue-next'
import { ref } from 'vue'

import type { RetrievalMode } from '@/types/api'

// 5A: static layout only. Sending is not wired to /api/v1/chat/stream yet (5B).
const MODE_OPTIONS: Array<{ label: string; value: RetrievalMode }> = [
  { label: 'VECTOR · 向量检索', value: 'VECTOR' },
  { label: 'BM25 · 关键词检索', value: 'BM25' },
  { label: 'HYBRID_RRF · 混合检索（RRF 融合）', value: 'HYBRID_RRF' },
  { label: 'HYBRID_RRF_RERANK · 混合检索 + 精排', value: 'HYBRID_RRF_RERANK' },
]

const mode = ref<RetrievalMode>('HYBRID_RRF_RERANK')
const input = ref('')

function handleSend(): void {
  MessagePlugin.info('SSE 流式对话将在 5B 实现')
}
</script>

<template>
  <div class="chat-view">
    <div class="chat-messages">
      <div class="chat-messages__empty">
        <Empty
          title="开始新对话"
          description="在下方输入问题，系统会基于所选知识库检索并生成带引用的回答。"
        />
      </div>
    </div>

    <footer class="chat-composer">
      <div class="chat-composer__inner">
        <div class="chat-composer__toolbar">
          <span class="chat-composer__label">检索模式</span>
          <Select v-model="mode" :options="MODE_OPTIONS" size="small" class="chat-composer__select" />
        </div>
        <div class="chat-composer__row">
          <Textarea
            v-model="input"
            class="chat-composer__input"
            placeholder="输入你的问题…"
            :autosize="{ minRows: 2, maxRows: 6 }"
          />
          <Button theme="primary" class="chat-composer__send" @click="handleSend">
            <template #icon><SendIcon /></template>
            发送
          </Button>
        </div>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.chat-view {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 24px;
}

.chat-messages__empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
}

.chat-composer {
  flex: none;
  padding: 12px 24px 20px;
  border-top: 1px solid var(--td-component-stroke);
  background-color: var(--td-bg-color-container);
}

.chat-composer__inner {
  max-width: 860px;
  margin: 0 auto;
}

.chat-composer__toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.chat-composer__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.chat-composer__select {
  width: 280px;
}

.chat-composer__row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
}

.chat-composer__input {
  flex: 1;
  min-width: 0;
}

.chat-composer__send {
  flex: none;
}
</style>
