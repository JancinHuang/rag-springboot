<script setup lang="ts">
import { SearchIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Empty,
  Form,
  FormItem,
  Input,
  InputNumber,
  MessagePlugin,
  Select,
  Skeleton,
  Table,
  Tag,
  Tooltip,
} from 'tdesign-vue-next'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { computed, onMounted, reactive, ref } from 'vue'

import * as retrievalApi from '@/api/retrieval'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { RetrievalMode, RetrievalResponse } from '@/types/api'

const kbStore = useKbStore()

const MODE_OPTIONS: Array<{ label: string; value: RetrievalMode }> = [
  { label: 'VECTOR · 向量检索', value: 'VECTOR' },
  { label: 'BM25 · 关键词检索', value: 'BM25' },
  { label: 'HYBRID_RRF · 混合检索（RRF 融合）', value: 'HYBRID_RRF' },
  { label: 'HYBRID_RRF_RERANK · 混合检索 + 精排', value: 'HYBRID_RRF_RERANK' },
]

const form = reactive<{
  kbId: string
  query: string
  mode: RetrievalMode
  topK: number
  rerankTopN: number
}>({
  kbId: '',
  query: '',
  mode: 'HYBRID_RRF_RERANK',
  topK: 20,
  rerankTopN: 5,
})

const loading = ref(false)
const result = ref<RetrievalResponse | null>(null)

const kbOptions = computed(() => kbStore.items.map((kb) => ({ label: kb.name, value: kb.id })))
const isRerankMode = computed(() => form.mode === 'HYBRID_RRF_RERANK')
const modeHint = computed(() =>
  isRerankMode.value
    ? 'HYBRID_RRF_RERANK 经 Cross-encoder 精排后按 rerankTopN 截断（默认最多 5 条）。'
    : '当前模式按 topK 返回候选（默认 20 条）；rerankTopN 仅对 HYBRID_RRF_RERANK 生效。',
)

// TDesign's Table types use the default TableRowData generic; cell slots are typed loosely.
// `cell` points at a dedicated slot name: a string `title` that equals a slot name would be
// used by TDesign for the header too, where slot params have no `row`.
const columns: PrimaryTableCol[] = [
  { colKey: 'rank', title: 'rank', width: 64, align: 'right' },
  { colKey: 'parentId', title: 'parentId', width: 120, cell: 'parentIdCell' },
  { colKey: 'chunkIndex', title: 'chunkIndex', width: 100, align: 'right' },
  { colKey: 'docId', title: 'docId', width: 120, cell: 'docIdCell' },
  { colKey: 'score', title: 'score', width: 100, align: 'right', cell: 'scoreCell' },
  { colKey: 'source', title: 'source', width: 100, cell: 'sourceCell' },
  { colKey: 'content', title: 'content', minWidth: 360, cell: 'contentCell' },
]

const CONTENT_PREVIEW_LENGTH = 80

/** First 80 characters of the parent content (code-point safe) with an ellipsis. */
function previewContent(content: string): string {
  const chars = Array.from(content ?? '')
  if (chars.length <= CONTENT_PREVIEW_LENGTH) {
    return chars.join('')
  }
  return `${chars.slice(0, CONTENT_PREVIEW_LENGTH).join('')}…`
}

type TagTheme = 'default' | 'primary' | 'warning' | 'success'

function sourceTheme(source: string): TagTheme {
  switch (source) {
    case 'VECTOR':
      return 'primary'
    case 'BM25':
      return 'default'
    case 'HYBRID':
      return 'warning'
    case 'RERANK':
      return 'success'
    default:
      return 'default'
  }
}

function shortId(id: string): string {
  return id.slice(0, 8)
}

function formatScore(score: number): string {
  return score.toFixed(4)
}

async function submit(): Promise<void> {
  if (!form.kbId) {
    MessagePlugin.warning('请选择知识库')
    return
  }
  loading.value = true
  try {
    // An empty query is sent on purpose: the backend answers 400 and its message is shown.
    result.value = await retrievalApi.search({
      kbId: form.kbId,
      query: form.query,
      mode: form.mode,
      topK: form.topK,
      rerankTopN: form.rerankTopN,
    })
  } catch (error) {
    // 400 (blank query / invalid params) and 404 (unknown KB) carry the backend message.
    MessagePlugin.error(toErrorMessage(error))
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  if (kbStore.items.length === 0) {
    try {
      await kbStore.load()
    } catch (error) {
      MessagePlugin.error(toErrorMessage(error))
    }
  }
})
</script>

<template>
  <section class="page rd-page">
    <header class="rd-page__header">
      <h1 class="page__title">检索调试</h1>
      <p class="page__desc">测试四种检索模式，查看返回结果与各阶段耗时（telemetry）。</p>
    </header>

    <Form class="rd-form" :data="form" label-align="top">
      <div class="rd-form__row">
        <FormItem label="知识库" name="kbId" class="rd-form__kb">
          <Select v-model="form.kbId" :options="kbOptions" placeholder="请选择知识库" clearable />
        </FormItem>
        <FormItem label="检索模式" name="mode" class="rd-form__mode">
          <Select v-model="form.mode" :options="MODE_OPTIONS" />
        </FormItem>
        <FormItem label="topK" name="topK">
          <InputNumber v-model="form.topK" :min="1" :max="100" :decimal-places="0" theme="normal" />
        </FormItem>
        <FormItem label="rerankTopN" name="rerankTopN">
          <InputNumber
            v-model="form.rerankTopN"
            :min="1"
            :max="20"
            :decimal-places="0"
            :disabled="!isRerankMode"
            theme="normal"
          />
        </FormItem>
      </div>
      <FormItem label="检索问题" name="query">
        <div class="rd-query">
          <Input
            v-model="form.query"
            placeholder="输入检索问题，例如：ESP32 有多少个 GPIO"
            clearable
            @enter="submit"
          />
          <Button theme="primary" :loading="loading" @click="submit">
            <template #icon><SearchIcon /></template>
            检索
          </Button>
        </div>
      </FormItem>
    </Form>
    <p class="rd-hint">{{ modeHint }}</p>

    <template v-if="result">
      <div class="rd-telemetry">
        <div class="rd-stat">
          <span class="rd-stat__label">recall_ms</span>
          <span class="rd-stat__value">{{ result.telemetry.recall_ms }} <small>ms</small></span>
        </div>
        <div class="rd-stat">
          <span class="rd-stat__label">rerank_ms</span>
          <span class="rd-stat__value">{{ result.telemetry.rerank_ms }} <small>ms</small></span>
        </div>
        <div class="rd-stat">
          <span class="rd-stat__label">ttft_ms</span>
          <span class="rd-stat__value">{{ result.telemetry.ttft_ms }} <small>ms</small></span>
        </div>
        <div class="rd-stat">
          <span class="rd-stat__label">total_ms</span>
          <span class="rd-stat__value">{{ result.telemetry.total_ms }} <small>ms</small></span>
        </div>
        <span class="rd-telemetry__note">检索接口的 ttft_ms 恒为 0（首字延迟由流式问答统计）</span>
      </div>

      <div class="rd-results">
        <div class="rd-results__head">
          <h2 class="rd-results__title">检索结果</h2>
          <span class="rd-results__meta">{{ result.results.length }} 条 · 模式 {{ result.mode }}</span>
        </div>
        <Table row-key="rank" :data="result.results" :columns="columns" :loading="loading" hover>
          <template #parentIdCell="{ row }">
            <Tooltip :content="row.parentId">
              <span class="rd-mono">{{ shortId(row.parentId) }}</span>
            </Tooltip>
          </template>
          <template #docIdCell="{ row }">
            <Tooltip :content="row.docId">
              <span class="rd-mono">{{ shortId(row.docId) }}</span>
            </Tooltip>
          </template>
          <template #scoreCell="{ row }">
            {{ formatScore(row.score) }}
          </template>
          <template #sourceCell="{ row }">
            <Tag size="small" variant="light" :theme="sourceTheme(row.source)">{{ row.source }}</Tag>
          </template>
          <template #contentCell="{ row }">
            <Tooltip
              :content="row.content"
              placement="top"
              :overlay-inner-style="{
                maxWidth: '520px',
                maxHeight: '320px',
                overflowY: 'auto',
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-word',
              }"
            >
              <span class="rd-content">{{ previewContent(row.content) }}</span>
            </Tooltip>
          </template>
          <template #empty>
            <Empty title="没有命中结果" description="换一个关键词或检索模式再试。" />
          </template>
        </Table>
      </div>
    </template>

    <div v-else-if="loading" class="rd-loading">
      <Skeleton v-for="n in 4" :key="n" theme="paragraph" />
    </div>

    <div v-else class="rd-empty">
      <Empty title="还没有检索结果" description="选择知识库并输入问题后点击「检索」。" />
    </div>
  </section>
</template>

<style scoped>
.rd-page__header {
  margin-bottom: 16px;
}

.rd-form {
  padding: 16px 20px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.rd-form__row {
  display: flex;
  flex-wrap: wrap;
  gap: 0 16px;
}

.rd-form__kb {
  flex: 0 1 240px;
  min-width: 180px;
}

.rd-form__mode {
  flex: 0 1 320px;
  min-width: 240px;
}

.rd-query {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rd-hint {
  margin: 8px 2px 16px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.rd-telemetry {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px 32px;
  padding: 12px 20px;
  margin-bottom: 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.rd-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.rd-stat__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.rd-stat__value {
  color: var(--td-text-color-primary);
  font-size: 18px;
  font-weight: 600;
  line-height: 24px;
}

.rd-stat__value small {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  font-weight: 400;
}

.rd-telemetry__note {
  margin-left: auto;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.rd-results {
  padding: 16px 20px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.rd-results__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.rd-results__title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
  color: var(--td-text-color-primary);
}

.rd-results__meta {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.rd-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.rd-content {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--td-text-color-primary);
  font-size: 13px;
  line-height: 22px;
  cursor: default;
}

.rd-loading {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 24px 20px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.rd-empty {
  padding: 64px 0;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}
</style>
