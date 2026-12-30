<script setup lang="ts">
import { RefreshIcon } from 'tdesign-icons-vue-next'
import { Button, Empty, MessagePlugin, Skeleton, Tag, Tooltip } from 'tdesign-vue-next'
import { computed, onMounted, ref } from 'vue'

import * as systemApi from '@/api/system'
import { toErrorMessage } from '@/stores/kb'
import type { SystemSettingsResponse } from '@/types/api'

const loading = ref(false)
const settings = ref<SystemSettingsResponse | null>(null)
const error = ref<string | null>(null)

const ENGINE_LABELS: Record<string, string> = {
  metadataStore: '元数据存储',
  vectorStore: '向量存储',
  keywordIndex: '关键词索引',
  fusion: '融合算法',
  reranker: '精排模型',
  chat: '对话能力',
}

const FEATURE_ITEMS = [
  {
    key: 'queryRewrite',
    label: '问题重写',
    hint: '检索前用 LLM 改写口语化问题（app.chat.query-rewrite-enabled）',
  },
  { key: 'rerank', label: 'Rerank 精排', hint: 'Cross-encoder 精排，失败自动降级 HYBRID_RRF' },
  { key: 'citation', label: '行内引用', hint: '回答中的 [编号] 引用与引用来源弹窗' },
  { key: 'suggestedQuestions', label: '推荐追问', hint: 'done 事件下发 2-3 条推荐追问' },
  { key: 'feedback', label: '回答反馈', hint: 'assistant 消息的点赞 / 点踩反馈' },
]

const engineEntries = computed(() => Object.entries(settings.value?.engine ?? {}))
const features = computed(() =>
  FEATURE_ITEMS.map((item) => ({
    ...item,
    on: !!settings.value?.retrieval.features[item.key],
  })),
)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    settings.value = await systemApi.getSettings()
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

function formatMs(value: number): string {
  return `${value.toLocaleString('zh-CN')} ms`
}

function stateText(on: boolean, onText = '启用', offText = '未启用'): string {
  return on ? onText : offText
}

onMounted(load)
</script>

<template>
  <section class="page settings-page">
    <header class="settings-page__header">
      <div>
        <h1 class="page__title">系统设置</h1>
        <p class="page__desc">
          当前进程配置的只读视图（application.yml 与 .env 中的非敏感项）；修改后需重启后端服务。
        </p>
      </div>
      <Button variant="outline" :loading="loading" @click="load">
        <template #icon><RefreshIcon /></template>
        刷新
      </Button>
    </header>

    <div v-if="loading && !settings" class="settings-skeleton">
      <Skeleton
        v-for="n in 4"
        :key="n"
        theme="paragraph"
        :row-col="[{ width: '30%', height: '20px' }, { width: '100%', height: '64px' }]"
      />
    </div>

    <div v-else-if="error && !settings" class="settings-error">
      <Empty title="加载系统配置失败" :description="error">
        <template #action>
          <Button theme="primary" variant="outline" @click="load">重试</Button>
        </template>
      </Empty>
    </div>

    <template v-else-if="settings">
      <section class="settings-section">
        <div class="settings-section__head">
          <h2>架构选型</h2>
          <span>元数据、向量、关键词检索与融合链路</span>
        </div>
        <div class="engine-grid">
          <div v-for="[key, value] in engineEntries" :key="key" class="engine-card">
            <span class="engine-card__label">{{ ENGINE_LABELS[key] ?? key }}</span>
            <span class="engine-card__value">{{ value }}</span>
          </div>
        </div>
      </section>

      <section class="settings-section">
        <div class="settings-section__head">
          <h2>检索管线</h2>
          <span>检索模式：{{ settings.retrieval.modes.join(' / ') }}</span>
        </div>
        <div class="settings-card">
          <div class="settings-card__title">功能开关</div>
          <div class="feature-row">
            <Tooltip v-for="item in features" :key="item.key" :content="item.hint" placement="top">
              <Tag :theme="item.on ? 'success' : 'default'" variant="light" size="medium">
                {{ item.label }} · {{ stateText(item.on) }}
              </Tag>
            </Tooltip>
          </div>
          <div class="kv-grid">
            <div class="kv">
              <span>默认 topK</span><strong>{{ settings.retrieval.defaultTopK }}</strong>
            </div>
            <div class="kv">
              <span>topK 上限</span><strong>{{ settings.retrieval.maxTopK }}</strong>
            </div>
            <div class="kv">
              <span>默认 rerankTopN</span><strong>{{ settings.retrieval.defaultRerankTopN }}</strong>
            </div>
            <div class="kv">
              <span>rerankTopN 上限</span><strong>{{ settings.retrieval.maxRerankTopN }}</strong>
            </div>
            <div class="kv">
              <span>查询最大长度</span><strong>{{ settings.retrieval.maxQueryLength }}</strong>
            </div>
            <div class="kv">
              <span>RRF 常数 k</span><strong>{{ settings.retrieval.rrfK }}</strong>
            </div>
          </div>
        </div>
      </section>

      <section class="settings-section">
        <div class="settings-section__head">
          <h2>对话配置</h2>
          <span>SSE 流式问答与上下文参数</span>
        </div>
        <div class="settings-card">
          <div class="kv-grid">
            <div class="kv">
              <span>SSE 超时</span><strong>{{ formatMs(settings.chat.sseTimeoutMs) }}</strong>
            </div>
            <div class="kv">
              <span>历史消息注入条数</span><strong>{{ settings.chat.historyMessages }}</strong>
            </div>
            <div class="kv">
              <span>问题重写</span>
              <strong>
                <Tag
                  :theme="settings.chat.queryRewriteEnabled ? 'success' : 'default'"
                  variant="light"
                  size="small"
                >
                  {{ stateText(settings.chat.queryRewriteEnabled, '开启', '关闭') }}
                </Tag>
              </strong>
            </div>
          </div>
        </div>
      </section>

      <section class="settings-section">
        <div class="settings-section__head">
          <h2>模型服务</h2>
          <span>Chat LLM、Embedding 与 Reranker（不展示密钥）</span>
        </div>
        <div class="model-grid">
          <div class="model-card">
            <div class="model-card__head">
              <span class="model-card__title">Chat LLM</span>
              <Tag
                :theme="settings.llm.configured ? 'success' : 'danger'"
                variant="light"
                size="small"
              >
                {{ stateText(settings.llm.configured, '已配置', '未配置') }}
              </Tag>
            </div>
            <dl class="kv-list">
              <div><dt>模型</dt><dd class="mono">{{ settings.llm.model || '—' }}</dd></div>
              <div><dt>Base URL</dt><dd class="mono">{{ settings.llm.baseUrl || '—' }}</dd></div>
              <div>
                <dt>API Key</dt>
                <dd>{{ stateText(settings.llm.apiKeyConfigured, '已配置', '未设置') }}</dd>
              </div>
              <div><dt>temperature</dt><dd class="mono">{{ settings.llm.temperature }}</dd></div>
              <div><dt>连接超时</dt><dd>{{ formatMs(settings.llm.connectTimeoutMs) }}</dd></div>
              <div><dt>响应超时</dt><dd>{{ formatMs(settings.llm.responseTimeoutMs) }}</dd></div>
              <div><dt>流式超时</dt><dd>{{ formatMs(settings.llm.streamTimeoutMs) }}</dd></div>
            </dl>
          </div>

          <div class="model-card">
            <div class="model-card__head">
              <span class="model-card__title">Embedding</span>
              <Tag
                :theme="settings.embedding.configured ? 'success' : 'warning'"
                variant="light"
                size="small"
              >
                {{ stateText(settings.embedding.configured, '已配置', '占位模式') }}
              </Tag>
            </div>
            <dl class="kv-list">
              <div><dt>Provider</dt><dd class="mono">{{ settings.embedding.provider }}</dd></div>
              <div><dt>模型</dt><dd class="mono">{{ settings.embedding.model || '—' }}</dd></div>
              <div>
                <dt>Base URL</dt>
                <dd class="mono">{{ settings.embedding.baseUrl || '—' }}</dd>
              </div>
              <div>
                <dt>API Key</dt>
                <dd>{{ stateText(settings.embedding.apiKeyConfigured, '已配置', '未设置') }}</dd>
              </div>
              <div><dt>向量维度</dt><dd class="mono">{{ settings.embedding.dimension }}</dd></div>
              <div><dt>批大小</dt><dd>{{ settings.embedding.batchSize }}</dd></div>
              <div>
                <dt>超时 / 重试</dt>
                <dd>
                  {{ formatMs(settings.embedding.connectTimeoutMs) }} /
                  {{ formatMs(settings.embedding.readTimeoutMs) }} · {{ settings.embedding.maxRetries }}
                  次
                </dd>
              </div>
            </dl>
          </div>

          <div class="model-card">
            <div class="model-card__head">
              <span class="model-card__title">Reranker</span>
              <Tag
                :theme="settings.reranker.configured ? 'success' : 'warning'"
                variant="light"
                size="small"
              >
                {{ stateText(settings.reranker.configured, '已配置', '未配置') }}
              </Tag>
            </div>
            <dl class="kv-list">
              <div><dt>Provider</dt><dd class="mono">{{ settings.reranker.provider || 'local' }}</dd></div>
              <div><dt>模型</dt><dd class="mono">{{ settings.reranker.model || '—' }}</dd></div>
              <div><dt>Endpoint</dt><dd class="mono">{{ settings.reranker.url || '—' }}</dd></div>
              <div>
                <dt>API Key</dt>
                <dd>
                  {{ stateText(settings.reranker.apiKeyConfigured, '已配置', '未设置') }}
                </dd>
              </div>
              <div>
                <dt>连接超时</dt><dd>{{ formatMs(settings.reranker.connectTimeoutMs) }}</dd>
              </div>
              <div><dt>读取超时</dt><dd>{{ formatMs(settings.reranker.readTimeoutMs) }}</dd></div>
            </dl>
            <p class="model-card__note">
              未配置或调用失败时，HYBRID_RRF_RERANK 自动降级为 HYBRID_RRF 结果。
            </p>
          </div>
        </div>
      </section>

      <section class="settings-section">
        <div class="settings-section__head">
          <h2>存储与数据源</h2>
          <span>本地上传目录、Lucene 索引与双数据库状态</span>
        </div>
        <div class="settings-card">
          <div class="kv-grid">
            <div class="kv">
              <span>服务端口</span><strong class="mono">{{ settings.server.port }}</strong>
            </div>
            <div class="kv">
              <span>单文件上限</span><strong>{{ settings.server.maxFileSize }}</strong>
            </div>
            <div class="kv">
              <span>请求上限</span><strong>{{ settings.server.maxRequestSize }}</strong>
            </div>
            <div class="kv">
              <span>上传根目录</span><strong class="mono">{{ settings.storage.uploadRoot }}</strong>
            </div>
            <div class="kv">
              <span>BM25 索引路径</span>
              <strong class="mono">{{ settings.storage.bm25IndexPath }}</strong>
            </div>
          </div>
          <div class="ds-grid">
            <div class="ds-card">
              <div class="ds-card__head">
                <span>MySQL · 元数据</span>
                <Tag
                  :theme="settings.mysql.status === 'UP' ? 'success' : 'danger'"
                  variant="light"
                  size="small"
                >
                  {{ settings.mysql.status }}
                </Tag>
              </div>
              <p class="mono">{{ settings.mysql.host }}:{{ settings.mysql.port }} / {{ settings.mysql.database }}</p>
            </div>
            <div class="ds-card">
              <div class="ds-card__head">
                <span>PostgreSQL + pgvector · 向量</span>
                <Tag
                  :theme="settings.postgres.status === 'UP' ? 'success' : 'danger'"
                  variant="light"
                  size="small"
                >
                  {{ settings.postgres.status }}
                </Tag>
              </div>
              <p class="mono">{{ settings.postgres.host }}:{{ settings.postgres.port }} / {{ settings.postgres.database }}</p>
            </div>
          </div>
        </div>
      </section>
    </template>
  </section>
</template>

<style scoped>
.settings-page__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.settings-skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.settings-error {
  padding: 64px 0;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.settings-section {
  margin-bottom: 20px;
}

.settings-section__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.settings-section__head h2 {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
}

.settings-section__head span {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.engine-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
}

.engine-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.engine-card__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.engine-card__value {
  color: var(--td-text-color-primary);
  font-size: 14px;
  font-weight: 600;
  line-height: 22px;
  word-break: break-word;
}

.settings-card {
  padding: 16px 20px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.settings-card__title {
  margin-bottom: 10px;
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.feature-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.kv-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 12px 24px;
  padding-top: 14px;
  border-top: 1px solid var(--td-component-stroke);
}

.kv {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.kv > span {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.kv > strong {
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
  line-height: 22px;
  word-break: break-word;
}

.model-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 12px;
}

.model-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.model-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.model-card__title {
  color: var(--td-text-color-primary);
  font-size: 14px;
  font-weight: 600;
}

.model-card__note {
  margin: 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
}

.kv-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
}

.kv-list > div {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.kv-list dt {
  flex: none;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.kv-list dd {
  margin: 0;
  min-width: 0;
  color: var(--td-text-color-primary);
  font-size: 13px;
  text-align: right;
  word-break: break-all;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.ds-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 12px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--td-component-stroke);
}

.ds-card {
  padding: 12px 14px;
  border-radius: 6px;
  background-color: var(--td-bg-color-secondarycontainer);
}

.ds-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.ds-card p {
  margin: 0;
  color: var(--td-text-color-secondary);
  font-size: 12px;
  word-break: break-all;
}
</style>
