<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  AlertTriangle,
  ArrowRight,
  CopyCheck,
  FolderArchive,
  GitCommitHorizontal,
  HardDrive,
  RefreshCw,
  ShieldCheck
} from 'lucide-vue-next'
import { api, errText } from '../api'
import { CATEGORY_LABELS, fmtSize } from '../utils'
import { CATEGORY_COLORS, planStatusMeta } from '../status'
import type { Dashboard } from '../types'

const emit = defineEmits<{
  (e: 'navigate', tab: 'scan' | 'plans' | 'quarantine'): void
}>()

const data = ref<Dashboard | null>(null)
const loading = ref(true)
const failed = ref(false)

async function refresh() {
  loading.value = true
  failed.value = false
  try {
    data.value = (await api.dashboard()).data
  } catch (e) {
    failed.value = true
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

const totalPlans = computed(() =>
  Object.values(data.value?.plans ?? {}).reduce((sum, n) => sum + Number(n), 0)
)

const planBreakdown = computed(() =>
  Object.entries(data.value?.plans ?? {})
    .filter(([, count]) => Number(count) > 0)
    .map(([status, count]) => ({
      status,
      count: Number(count),
      meta: planStatusMeta(status)
    }))
)

const categoryRows = computed(() => {
  const cats = data.value?.categories ?? {}
  const entries = Object.entries(cats)
    .map(([key, count]) => ({
      key,
      label: CATEGORY_LABELS[key] ?? key,
      count: Number(count),
      color: CATEGORY_COLORS[key] ?? CATEGORY_COLORS.OTHER
    }))
    .filter(item => item.count > 0)
    .sort((a, b) => b.count - a.count)
  const total = Math.max(1, entries.reduce((sum, item) => sum + item.count, 0))
  return entries.map(item => ({
    ...item,
    pct: Math.max(1, Math.round((item.count / total) * 100)),
    exactPct: ((item.count / total) * 100).toFixed(1)
  }))
})

refresh()

defineExpose({ refresh })
</script>

<template>
  <div class="ark-section-gap">
    <div v-if="failed" class="ark-callout tone-red">
      <div class="ark-callout-body">
        <AlertTriangle :size="17" :stroke-width="1.8" aria-hidden="true" />
        <span>仪表盘数据加载失败，请确认本地 FileArk 服务已启动并监听 8080 端口。</span>
      </div>
      <el-button size="small" type="primary" @click="refresh">
        <RefreshCw :size="13" :stroke-width="1.8" style="margin-right: 5px" aria-hidden="true" />
        重试加载
      </el-button>
    </div>

    <!-- 骨架屏 -->
    <template v-if="loading && !data">
      <div class="bento-kpi">
        <div v-for="i in 4" :key="i" class="ark-card">
          <div class="ark-skeleton" style="width: 96px; height: 14px; margin-bottom: 16px" />
          <div class="ark-skeleton" style="width: 120px; height: 30px; margin-bottom: 12px" />
          <div class="ark-skeleton" style="width: 160px; height: 13px" />
        </div>
      </div>
      <div class="ark-card">
        <div class="ark-skeleton" style="width: 240px; height: 16px; margin-bottom: 18px" />
        <div class="ark-skeleton" style="width: 100%; height: 14px; margin-bottom: 20px" />
        <div class="cat-grid">
          <div v-for="i in 4" :key="i" class="ark-skeleton" style="height: 44px" />
        </div>
      </div>
    </template>

    <!-- Bento KPI 指标卡 -->
    <template v-else-if="!failed">
      <section class="bento-kpi" aria-label="核心存储指标">
        <article class="ark-card kpi-card">
          <div class="kpi-head">
            <span class="kpi-label">已索引文件</span>
            <span class="kpi-icon tone-primary" aria-hidden="true">
              <FolderArchive :size="16" :stroke-width="1.8" />
            </span>
          </div>
          <div class="kpi-value ark-mono">{{ (data?.indexedFiles ?? 0).toLocaleString() }}</div>
          <div class="kpi-foot">
            <span class="ark-mono">{{ fmtSize(data?.indexedBytes ?? 0) }}</span>
            <span class="foot-sep">·</span>
            <span>共 <strong class="ark-mono">{{ data?.totalScans ?? 0 }}</strong> 次扫描</span>
          </div>
        </article>

        <article class="ark-card kpi-card kpi-clickable" @click="emit('navigate', 'scan')">
          <div class="kpi-head">
            <span class="kpi-label">确认重复组</span>
            <span class="kpi-icon tone-red" aria-hidden="true">
              <CopyCheck :size="16" :stroke-width="1.8" />
            </span>
          </div>
          <div class="kpi-value ark-mono">{{ (data?.duplicateGroups ?? 0).toLocaleString() }}</div>
          <div class="kpi-foot">
            <span class="reclaim-tag">
              可释放 <strong class="ark-mono">{{ fmtSize(data?.reclaimableBytes ?? 0) }}</strong>
            </span>
          </div>
        </article>

        <article class="ark-card kpi-card kpi-clickable" @click="emit('navigate', 'quarantine')">
          <div class="kpi-head">
            <span class="kpi-label">安全区保护</span>
            <span class="kpi-icon tone-green" aria-hidden="true">
              <ShieldCheck :size="16" :stroke-width="1.8" />
            </span>
          </div>
          <div class="kpi-value ark-mono">{{ (data?.quarantine?.items ?? 0).toLocaleString() }}</div>
          <div class="kpi-foot">
            <span class="ark-mono">{{ fmtSize(data?.quarantine?.bytes ?? 0) }}</span>
            <span v-if="(data?.quarantine?.expired ?? 0) > 0" class="ark-pill tone-red" style="padding: 1px 8px">
              <span class="ark-pill-dot" />
              {{ data?.quarantine?.expired }} 已到期
            </span>
            <span v-else class="foot-muted">均在 30 天保护期内</span>
          </div>
        </article>

        <article class="ark-card kpi-card kpi-clickable" @click="emit('navigate', 'plans')">
          <div class="kpi-head">
            <span class="kpi-label">事务计划</span>
            <span class="kpi-icon tone-violet" aria-hidden="true">
              <GitCommitHorizontal :size="16" :stroke-width="1.8" />
            </span>
          </div>
          <div class="kpi-value ark-mono">{{ totalPlans.toLocaleString() }}</div>
          <div class="kpi-pills">
            <span
              v-for="item in planBreakdown"
              :key="item.status"
              class="ark-pill"
              :class="[`tone-${item.meta.tone}`, { 'is-pulse': item.meta.pulse }]"
              style="padding: 1px 8px; font-size: 11px"
            >
              <span class="ark-pill-dot" />
              {{ item.meta.label }}
              <span class="ark-mono">{{ item.count }}</span>
            </span>
            <span v-if="planBreakdown.length === 0" class="foot-muted">暂无执行计划</span>
          </div>
        </article>
      </section>

      <!-- 最近扫描存储分布 -->
      <section v-if="data?.latestScan" class="ark-card">
        <div class="ark-card-head">
          <div class="storage-head-left">
            <h2 class="ark-card-title">
              <HardDrive :size="16" :stroke-width="1.8" aria-hidden="true" />
              最近扫描存储分布
            </h2>
            <span class="scan-path-badge ark-mono" :title="data.latestScan.rootPath">
              #{{ data.latestScan.id }} · {{ data.latestScan.rootPath }}
            </span>
          </div>
          <el-button size="small" @click="emit('navigate', 'scan')">
            查看重复组
            <ArrowRight :size="13" :stroke-width="1.8" style="margin-left: 4px" aria-hidden="true" />
          </el-button>
        </div>

        <div v-if="categoryRows.length > 0">
          <div class="seg-bar" role="img" aria-label="文件类别数量占比条">
            <div
              v-for="cat in categoryRows"
              :key="cat.key"
              class="seg-slice"
              :style="{ width: `${cat.exactPct}%`, backgroundColor: cat.color }"
              :title="`${cat.label}：${cat.count} 个（${cat.exactPct}%）`"
            />
          </div>

          <div class="cat-grid">
            <div v-for="cat in categoryRows" :key="cat.key" class="cat-item">
              <div class="cat-row-top">
                <span class="cat-label">
                  <span class="cat-dot" :style="{ backgroundColor: cat.color }" />
                  {{ cat.label }}
                </span>
                <span class="cat-metrics ark-mono">
                  <strong>{{ cat.count.toLocaleString() }}</strong>
                  <span class="cat-pct">{{ cat.exactPct }}%</span>
                </span>
              </div>
              <div class="cat-track">
                <div class="cat-fill" :style="{ width: `${cat.exactPct}%`, backgroundColor: cat.color }" />
              </div>
            </div>
          </div>
        </div>
        <div v-else class="ark-info-strip">
          <span>本次扫描未索引到普通文件。</span>
        </div>
      </section>

      <!-- 定制几何空态 -->
      <section v-else class="ark-empty">
        <svg class="ark-empty-art" viewBox="0 0 72 72" fill="none" aria-hidden="true">
          <rect x="8" y="8" width="56" height="56" rx="16" stroke="currentColor" stroke-opacity="0.22" stroke-width="1.5" stroke-dasharray="4 4" />
          <path d="M22 29.5 36 22l14 7.5v13L36 50l-14-7.5z" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
          <path d="M22 29.5 36 37l14-7.5M36 37v13" stroke="currentColor" stroke-opacity="0.55" stroke-width="1.8" stroke-linejoin="round" />
          <circle cx="52" cy="20" r="4" fill="currentColor" fill-opacity="0.28" />
        </svg>
        <h3 class="ark-empty-title">尚无已完成的扫描索引</h3>
        <p class="ark-empty-desc">
          选择任意本地目录启动一次扫描，FileArk 将完成分类建档、抽样分桶与 SHA-256 精确查重，且不会修改任何原始文件。
        </p>
        <el-button type="primary" @click="emit('navigate', 'scan')">
          立即前往扫描查重
          <ArrowRight :size="15" :stroke-width="1.8" style="margin-left: 6px" aria-hidden="true" />
        </el-button>
      </section>
    </template>
  </div>
</template>

<style scoped>
.bento-kpi {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.kpi-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kpi-clickable {
  cursor: pointer;
}

.kpi-clickable:hover {
  border-color: var(--ark-primary-border);
  transform: translateY(-2px);
  box-shadow: var(--ark-shadow-md), var(--ark-highlight);
}

.kpi-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kpi-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ark-text-2);
}

.kpi-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid transparent;
}

.kpi-icon.tone-primary {
  color: var(--ark-primary-bright);
  background: var(--ark-primary-tint);
  border-color: var(--ark-primary-border);
}

.kpi-icon.tone-red {
  color: var(--ark-red);
  background: var(--ark-red-tint);
  border-color: var(--ark-red-border);
}

.kpi-icon.tone-green {
  color: var(--ark-green);
  background: var(--ark-green-tint);
  border-color: var(--ark-green-border);
}

.kpi-icon.tone-violet {
  color: var(--ark-violet);
  background: var(--ark-violet-tint);
  border-color: var(--ark-violet-border);
}

.kpi-value {
  font-size: 28px;
  font-weight: 750;
  letter-spacing: -0.03em;
  line-height: 1.1;
  color: var(--ark-ink);
}

.kpi-foot {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--ark-text-2);
}

.foot-sep {
  color: var(--ark-text-3);
}

.foot-muted {
  font-size: 12px;
  color: var(--ark-text-3);
}

.reclaim-tag {
  color: var(--ark-green);
  font-weight: 600;
}

.kpi-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.storage-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
}

.scan-path-badge {
  font-size: 12px;
  color: var(--ark-text-2);
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
  padding: 2px 9px;
  border-radius: 6px;
  max-width: 440px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.seg-bar {
  display: flex;
  height: 11px;
  border-radius: 999px;
  overflow: hidden;
  background: var(--ark-surface-2);
  gap: 2px;
  margin-bottom: 18px;
}

.seg-slice {
  min-width: 4px;
  border-radius: 2px;
  transition: opacity 0.16s var(--ark-ease);
}

.seg-slice:hover {
  opacity: 0.82;
}

.cat-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 20px;
}

.cat-item {
  padding: 10px 12px;
  border-radius: var(--ark-radius-sm);
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
}

.cat-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 7px;
}

.cat-label {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ark-ink);
}

.cat-dot {
  width: 8px;
  height: 8px;
  border-radius: 3px;
  flex-shrink: 0;
}

.cat-metrics {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12.5px;
  color: var(--ark-ink);
}

.cat-pct {
  font-size: 11.5px;
  color: var(--ark-text-3);
}

.cat-track {
  height: 4px;
  border-radius: 999px;
  background: var(--ark-border);
  overflow: hidden;
}

.cat-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.4s var(--ark-ease);
}

@media (max-width: 1080px) {
  .bento-kpi {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .bento-kpi,
  .cat-grid {
    grid-template-columns: 1fr;
  }
}
</style>
