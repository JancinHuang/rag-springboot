<script setup lang="ts">
import { RefreshIcon } from 'tdesign-icons-vue-next'
import { Button, Empty, MessagePlugin, Skeleton, Tag, Tooltip } from 'tdesign-vue-next'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'

import * as dashboardApi from '@/api/dashboard'
import { toErrorMessage } from '@/stores/kb'
import type { DashboardOverviewResponse } from '@/types/api'

const router = useRouter()

const loading = ref(false)
const overview = ref<DashboardOverviewResponse | null>(null)
const error = ref<string | null>(null)

type TagTheme = 'default' | 'primary' | 'warning' | 'success'

function modeTheme(mode: string): TagTheme {
  switch (mode) {
    case 'VECTOR':
      return 'primary'
    case 'BM25':
      return 'default'
    case 'HYBRID_RRF':
      return 'warning'
    case 'HYBRID_RRF_RERANK':
      return 'success'
    default:
      return 'default'
  }
}

const kpis = computed(() => {
  const d = overview.value
  if (!d) {
    return []
  }
  return [
    {
      key: 'kb',
      label: '知识库',
      value: d.knowledgeBases,
      unit: '个',
      sub: 'MySQL rag_meta',
    },
    {
      key: 'docs',
      label: '文档',
      value: d.documents,
      unit: '个',
      sub: `就绪 ${d.documentsReady} · 处理中 ${d.documentsProcessing} · 失败 ${d.documentsFailed}`,
    },
    {
      key: 'sessions',
      label: '会话',
      value: d.conversations,
      unit: '个',
      sub: '历史对话总数',
    },
    {
      key: 'messages',
      label: '消息',
      value: d.messages,
      unit: '条',
      sub: `助手 ${d.assistantMessages} · 用户 ${Math.max(0, d.messages - d.assistantMessages)}`,
    },
    {
      key: 'logs',
      label: '检索调用',
      value: d.retrievalLogs,
      unit: '次',
      sub: `对话 ${d.chatRetrievalLogs} · 调试 ${Math.max(0, d.retrievalLogs - d.chatRetrievalLogs)}`,
    },
    {
      key: 'feedback',
      label: '回答反馈',
      value: d.feedbackUp + d.feedbackDown,
      unit: '条',
      sub: `👍 ${d.feedbackUp} · 👎 ${d.feedbackDown} · 好评率 ${
        d.feedbackUp + d.feedbackDown > 0
          ? Math.round((d.feedbackUp / (d.feedbackUp + d.feedbackDown)) * 100)
          : 0
      }%`,
    },
    {
      key: 'users',
      label: '用户',
      value: d.usersTotal,
      unit: '人',
      sub: `近 7 天活跃 ${d.activeUsers7d} · ADMIN ${roleCount('ADMIN')} · USER ${roleCount('USER')}`,
    },
  ]
})

function roleCount(role: string): number {
  return overview.value?.roleDistribution.find((row) => row.role === role)?.count ?? 0
}

const perfCards = computed(() => {
  const d = overview.value
  if (!d) {
    return []
  }
  return [
    { label: '平均召回 recall', value: `${formatMs(d.avgRecallMs)} ms` },
    { label: '平均精排 rerank', value: `${formatMs(d.avgRerankMs)} ms` },
    { label: '平均首字 ttft', value: `${formatMs(d.avgTtftMs)} ms` },
    { label: '平均总耗时 total', value: `${formatMs(d.avgTotalMs)} ms` },
    { label: 'P95 总耗时', value: `${d.p95TotalMs.toLocaleString('zh-CN')} ms` },
  ]
})

const modeRows = computed(() => {
  const d = overview.value
  if (!d) {
    return []
  }
  const total = Math.max(1, d.retrievalLogs)
  return d.modeDistribution.map((row) => ({
    mode: row.mode,
    count: row.count,
    percent: Math.round((row.count / total) * 100),
    theme: modeTheme(row.mode),
  }))
})

const trendRows = computed(() => {
  const list = overview.value?.dailyTrend ?? []
  const max = Math.max(1, ...list.flatMap((day) => [day.messages, day.retrievals]))
  const height = (value: number): string =>
    value === 0 ? '2px' : `${Math.max(6, Math.round((value / max) * 100))}%`
  return list.map((day) => ({
    date: day.date,
    label: day.date.slice(5),
    msgHeight: height(day.messages),
    retHeight: height(day.retrievals),
    tooltip: `${day.date} · 消息 ${day.messages} 条 · 检索 ${day.retrievals} 次`,
  }))
})

const hasTrend = computed(() =>
  (overview.value?.dailyTrend ?? []).some((day) => day.messages > 0 || day.retrievals > 0),
)

const userTrendRows = computed(() => {
  const list = overview.value?.newUsersTrend ?? []
  const max = Math.max(1, ...list.map((day) => day.count))
  return list.map((day) => ({
    date: day.date,
    label: day.date.slice(5),
    height: day.count === 0 ? '2px' : `${Math.max(6, Math.round((day.count / max) * 100))}%`,
    tooltip: `${day.date} · 新增用户 ${day.count} 人`,
  }))
})

const hasUserTrend = computed(() =>
  (overview.value?.newUsersTrend ?? []).some((day) => day.count > 0),
)

function formatMs(value: number): string {
  return value.toLocaleString('zh-CN', { maximumFractionDigits: 1 })
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    overview.value = await dashboardApi.getOverview()
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

function goLogs(): void {
  void router.push('/admin/retrieval-logs')
}

function goDebug(): void {
  void router.push('/admin/retrieval')
}

function goSettings(): void {
  void router.push('/admin/settings')
}

function goFeedback(): void {
  void router.push('/admin/feedback')
}

onMounted(load)
</script>

<template>
  <section class="page dash-page">
    <header class="dash-header">
      <div>
        <h1 class="page__title">运行概览</h1>
        <p class="page__desc">知识库、文档、对话与检索运行数据一览（实时聚合自 MySQL）。</p>
      </div>
      <Button variant="outline" :loading="loading" @click="load">
        <template #icon><RefreshIcon /></template>
        刷新
      </Button>
    </header>

    <div v-if="loading && !overview" class="dash-skeleton">
      <Skeleton
        v-for="n in 3"
        :key="n"
        theme="paragraph"
        :row-col="[{ width: '100%', height: '92px' }, { width: '100%', height: '160px' }]"
      />
    </div>

    <div v-else-if="error && !overview" class="dash-error">
      <Empty title="加载运行概览失败" :description="error">
        <template #action>
          <Button theme="primary" variant="outline" @click="load">重试</Button>
        </template>
      </Empty>
    </div>

    <template v-else-if="overview">
      <div class="kpi-grid">
        <div v-for="kpi in kpis" :key="kpi.key" class="kpi-card">
          <span class="kpi-card__label">{{ kpi.label }}</span>
          <span class="kpi-card__value">
            {{ kpi.value.toLocaleString('zh-CN') }}<small>{{ kpi.unit }}</small>
          </span>
          <span class="kpi-card__sub">{{ kpi.sub }}</span>
        </div>
      </div>

      <div class="dash-grid">
        <section class="dash-card">
          <div class="dash-card__head">
            <h2>近 7 天趋势</h2>
            <div class="trend-legend">
              <span><i class="dot dot--msg" />消息数</span>
              <span><i class="dot dot--ret" />检索次数</span>
            </div>
          </div>
          <div v-if="hasTrend" class="trend-chart">
            <div v-for="row in trendRows" :key="row.date" class="trend-day">
              <Tooltip :content="row.tooltip" placement="top">
                <div class="trend-day__bars">
                  <div class="trend-bar trend-bar--msg" :style="{ height: row.msgHeight }" />
                  <div class="trend-bar trend-bar--ret" :style="{ height: row.retHeight }" />
                </div>
              </Tooltip>
              <span class="trend-day__label">{{ row.label }}</span>
            </div>
          </div>
          <Empty v-else title="近 7 天暂无数据" description="发起检索或对话后，这里会出现趋势。" />
        </section>

        <section class="dash-card">
          <div class="dash-card__head">
            <h2>检索模式分布</h2>
            <span class="dash-card__meta">共 {{ overview.retrievalLogs }} 次</span>
          </div>
          <div v-if="modeRows.length" class="mode-bars">
            <div v-for="row in modeRows" :key="row.mode" class="mode-row">
              <div class="mode-row__head">
                <Tag size="small" variant="light" :theme="row.theme">{{ row.mode }}</Tag>
                <span>{{ row.count }} 次 · {{ row.percent }}%</span>
              </div>
              <div class="mode-row__track">
                <div
                  class="mode-row__fill"
                  :class="`mode-row__fill--${row.mode}`"
                  :style="{ width: `${row.percent}%` }"
                />
              </div>
            </div>
          </div>
          <Empty v-else title="暂无检索记录" description="在检索调试页发起检索后显示模式分布。" />
        </section>

        <section class="dash-card">
          <div class="dash-card__head">
            <h2>检索性能</h2>
            <span class="dash-card__meta">全部 retrieval_log 平均</span>
          </div>
          <div class="perf-grid">
            <div v-for="item in perfCards" :key="item.label" class="perf-item">
              <span>{{ item.label }}</span>
              <strong>{{ item.value }}</strong>
            </div>
          </div>
        </section>

        <section class="dash-card">
          <div class="dash-card__head">
            <h2>近 7 天新增用户</h2>
            <span class="dash-card__meta">
              角色分布：ADMIN {{ roleCount('ADMIN') }} · USER {{ roleCount('USER') }}
            </span>
          </div>
          <div v-if="hasUserTrend" class="trend-chart">
            <div v-for="row in userTrendRows" :key="row.date" class="trend-day">
              <Tooltip :content="row.tooltip" placement="top">
                <div class="trend-day__bars">
                  <div class="trend-bar trend-bar--user" :style="{ height: row.height }" />
                </div>
              </Tooltip>
              <span class="trend-day__label">{{ row.label }}</span>
            </div>
          </div>
          <Empty v-else title="近 7 天暂无新增用户" description="新用户注册或被管理员创建后会出现在这里。" />
        </section>
      </div>

      <div class="dash-shortcuts">
        <Button variant="outline" @click="goLogs">检索日志</Button>
        <Button variant="outline" @click="goDebug">检索调试</Button>
        <Button variant="outline" @click="goFeedback">回答反馈</Button>
        <Button variant="outline" @click="goSettings">系统设置</Button>
      </div>
    </template>
  </section>
</template>

<style scoped>
.dash-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.dash-skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dash-error {
  padding: 64px 0;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.kpi-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 18px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  transition:
    box-shadow 0.15s ease,
    transform 0.15s ease;
}

.kpi-card:hover {
  box-shadow: 0 2px 10px rgb(0 0 0 / 6%);
}

.kpi-card__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.kpi-card__value {
  color: var(--td-text-color-primary);
  font-size: 26px;
  font-weight: 600;
  line-height: 34px;
}

.kpi-card__value small {
  margin-left: 4px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
  font-weight: 400;
}

.kpi-card__sub {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
}

.dash-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(420px, 1fr));
  gap: 12px;
}

.dash-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 20px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.dash-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.dash-card__head h2 {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
  line-height: 22px;
}

.dash-card__meta {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.trend-legend {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.trend-legend span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 2px;
}

.dot--msg {
  background-color: var(--td-brand-color);
}

.dot--ret {
  background-color: var(--td-warning-color);
}

.trend-chart {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 8px;
  height: 190px;
  padding-top: 8px;
}

.trend-day {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  height: 100%;
}

.trend-day__bars {
  flex: 1;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 4px;
  cursor: default;
}

.trend-bar {
  width: 12px;
  max-width: 24%;
  border-radius: 3px 3px 0 0;
  transition: height 0.25s ease;
}

.trend-bar--msg {
  background-color: var(--td-brand-color);
}

.trend-bar--ret {
  background-color: var(--td-warning-color);
}

.trend-bar--user {
  background-color: var(--td-success-color);
}

.trend-day__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.mode-bars {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.mode-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.mode-row__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.mode-row__track {
  height: 8px;
  border-radius: 4px;
  background-color: var(--td-bg-color-secondarycontainer);
  overflow: hidden;
}

.mode-row__fill {
  height: 100%;
  border-radius: 4px;
  background-color: var(--td-brand-color);
  transition: width 0.3s ease;
}

.mode-row__fill--VECTOR {
  background-color: var(--td-brand-color);
}

.mode-row__fill--BM25 {
  background-color: var(--td-text-color-placeholder);
}

.mode-row__fill--HYBRID_RRF {
  background-color: var(--td-warning-color);
}

.mode-row__fill--HYBRID_RRF_RERANK {
  background-color: var(--td-success-color);
}

.perf-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 10px;
}

.perf-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: 6px;
  background-color: var(--td-bg-color-secondarycontainer);
}

.perf-item span {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.perf-item strong {
  color: var(--td-text-color-primary);
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
}

.recent-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.recent-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.15s ease;
}

.recent-item:hover {
  background-color: var(--td-bg-color-container-hover);
}

.recent-item:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: -2px;
}

.recent-item__main {
  flex: 1;
  min-width: 0;
}

.recent-item__title {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 13px;
  line-height: 20px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-item__meta {
  margin: 2px 0 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-item__arrow {
  flex: none;
  color: var(--td-text-color-placeholder);
  font-size: 14px;
}

.dash-shortcuts {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}
</style>
