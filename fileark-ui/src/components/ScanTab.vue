<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CheckCircle2,
  CopyCheck,
  Download,
  Eye,
  FolderOpen,
  Play,
  RotateCcw,
  ShieldAlert,
  Square,
  Trash2
} from 'lucide-vue-next'
import { api, errText } from '../api'
import { fmtSize, fmtTime, KEEP_STRATEGY_LABELS, pickKept, type KeepStrategy } from '../utils'
import {
  opStatusMeta,
  opTypeLabel,
  parseJsonSafe,
  planStatusMeta,
  scanStatusMeta,
  splitPath
} from '../status'
import type { DuplicateGroup, Plan, ScanRow } from '../types'

interface ScanStats {
  files?: number
  reclaimableBytes?: number
}

const rootPath = ref('')
const scans = ref<ScanRow[]>([])
const loadingScans = ref(true)
const selectedScanId = ref<number>()
const groups = ref<DuplicateGroup[]>([])
const loadingGroups = ref(false)
const keepStrategy = ref<KeepStrategy>('NEWEST')
const preview = ref<Plan | null>(null)
const previewGroupId = ref<number>()
const previewVisible = ref(false)
const quickDirs = ['~/Downloads', '~/Desktop', '~/Documents']

// 实时 SSE 流水线状态
const activeScanId = ref<number | null>(null)
const ssePhase = ref<'IDLE' | 'SCANNING' | 'SUSPECTING' | 'CONFIRMING' | 'DONE' | 'CANCELLED' | 'FAILED'>('IDLE')
const sseCount = ref(0)
const sseCurrent = ref('')
const sseSuspected = ref(0)
const sseConfirmedIndex = ref(0)
const sseConfirmedTotal = ref(0)

let es: EventSource | null = null

const isPipelineVisible = computed(() => ssePhase.value !== 'IDLE')
const isPipelineRunning = computed(() =>
  ssePhase.value === 'SCANNING' || ssePhase.value === 'SUSPECTING' || ssePhase.value === 'CONFIRMING'
)

const stageIndex = computed(() => {
  if (ssePhase.value === 'SCANNING') return 0
  if (ssePhase.value === 'SUSPECTING') return 1
  if (ssePhase.value === 'CONFIRMING') return 2
  if (ssePhase.value === 'DONE') return 3
  return -1
})

const totalCleanableCount = computed(() =>
  groups.value.reduce((n, g) => n + Math.max(0, g.members.length - 1), 0)
)

const totalReclaimable = computed(() =>
  groups.value.reduce((sum, g) => {
    const unit = g.members[0]?.size ?? 0
    return sum + unit * Math.max(0, g.members.length - 1)
  }, 0)
)

function statsOf(row: ScanRow): ScanStats | null {
  if (row.status !== 'DONE') return null
  return parseJsonSafe<ScanStats>(row.statsJson)
}

async function refreshScans() {
  loadingScans.value = true
  try {
    scans.value = (await api.listScans()).data
  } catch (e) {
    ElMessage.error(errText(e))
    return
  } finally {
    loadingScans.value = false
  }
  if (selectedScanId.value == null && scans.value.length > 0) {
    await selectScan(scans.value[0].id)
  } else if (selectedScanId.value != null) {
    await selectScan(selectedScanId.value)
  }
}

function startScan() {
  if (!rootPath.value.trim()) {
    ElMessage.warning('请输入要扫描的目录')
    return
  }
  launchScan(rootPath.value.trim())
}

function rescan(row: ScanRow) {
  rootPath.value = row.rootPath
  launchScan(row.rootPath)
}

async function cancelScan(row: ScanRow) {
  try {
    await ElMessageBox.confirm(
      `取消正在进行的扫描 #${row.id}（${row.rootPath}）？已索引的文件会保留。`,
      '取消扫描',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await api.cancelScan(row.id)
    ElMessage.success(`已请求取消扫描 #${row.id}`)
    await refreshScans()
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function cancelActiveScan() {
  if (activeScanId.value == null) return
  try {
    await api.cancelScan(activeScanId.value)
    ElMessage.success(`已请求取消扫描 #${activeScanId.value}`)
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

function launchScan(dir: string) {
  api
    .createScan(dir)
    .then(({ data }) => {
      ElMessage.success(`扫描 #${data.scanId} 已启动`)
      es?.close()
      activeScanId.value = data.scanId
      ssePhase.value = 'SCANNING'
      sseCount.value = 0
      sseCurrent.value = dir
      sseSuspected.value = 0
      sseConfirmedIndex.value = 0
      sseConfirmedTotal.value = 0

      const source = new EventSource(`/api/scans/${data.scanId}/events`)
      es = source
      source.addEventListener('progress', e => {
        const d = parseJsonSafe<{ count?: number; current?: string }>(e.data)
        if (d) {
          sseCount.value = d.count ?? sseCount.value
          sseCurrent.value = d.current ?? sseCurrent.value
        }
      })
      source.addEventListener('suspected', e => {
        const n = Number(e.data)
        if (Number.isFinite(n)) sseSuspected.value = n
        if (ssePhase.value === 'SCANNING') ssePhase.value = 'SUSPECTING'
      })
      source.addEventListener('confirmed', e => {
        ssePhase.value = 'CONFIRMING'
        const d = parseJsonSafe<{ index?: number; total?: number; members?: number }>(e.data)
        if (d) {
          sseConfirmedIndex.value = d.index ?? sseConfirmedIndex.value + 1
          sseConfirmedTotal.value = d.total ?? sseConfirmedTotal.value
        } else {
          sseConfirmedIndex.value += 1
        }
      })
      source.addEventListener('phase', e => {
        const p = e.data
        if (p === 'SCANNING' || p === 'SUSPECTING' || p === 'CONFIRMING') {
          ssePhase.value = p
        } else if (p === 'DONE' || p === 'CANCELLED' || p === 'FAILED') {
          ssePhase.value = p
          source.close()
          if (es === source) es = null
          selectedScanId.value = data.scanId
          refreshScans().then(() => {
            const finished = scans.value.find(s => s.id === data.scanId)
            const st = finished ? statsOf(finished) : null
            if (st?.files != null) sseCount.value = st.files
          })
        }
      })
      source.onerror = () => {
        if (source.readyState === EventSource.CLOSED) {
          if (es === source) es = null
          refreshScans()
        }
      }
      refreshScans()
    })
    .catch(e => ElMessage.error(errText(e)))
}

onUnmounted(() => {
  es?.close()
  es = null
})

let selectSeq = 0

async function selectScan(id: number) {
  selectedScanId.value = id
  const seq = ++selectSeq
  loadingGroups.value = true
  try {
    const { data } = await api.duplicates(id, 'CONFIRMED')
    if (seq === selectSeq) groups.value = data
  } catch (e) {
    if (seq === selectSeq) {
      groups.value = []
      ElMessage.error(errText(e))
    }
  } finally {
    if (seq === selectSeq) loadingGroups.value = false
  }
}

async function cleanAll() {
  if (!selectedScanId.value || groups.value.length === 0) {
    ElMessage.info('当前扫描没有可清理的确认重复组')
    return
  }
  const total = totalCleanableCount.value
  try {
    await ElMessageBox.confirm(
      `将为 ${groups.value.length} 个重复组生成一个清理计划：按「${KEEP_STRATEGY_LABELS[keepStrategy.value]}」，` +
        `其余 ${total} 个文件移入安全区（可整体撤销）。确认？`,
      '一键清理全部重复组',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    const { data: plan } = await api.createPlan({
      kind: 'DUPLICATE_CLEANUP_ALL',
      refId: selectedScanId.value,
      keepStrategy: keepStrategy.value
    })
    const { data: executed } = await api.execute(plan.id)
    ElMessage.success(`已清理 ${total} 个重复副本（计划 #${executed.id}），可到执行中心撤销`)
    await selectScan(selectedScanId.value)
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function previewGroup(g: DuplicateGroup) {
  try {
    const { data } = await api.dryRun({
      kind: 'DUPLICATE_CLEANUP',
      refId: g.id,
      keepStrategy: keepStrategy.value
    })
    const kept = pickKept(g.members, keepStrategy.value)
    preview.value = { ...data, description: `${data.description} —— 将保留: ${kept?.path ?? '(空组)'}` }
    previewGroupId.value = g.id
    previewVisible.value = true
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function createPlanFromPreview() {
  if (!preview.value || !previewGroupId.value) return
  try {
    const { data: created } = await api.createPlan({
      kind: 'DUPLICATE_CLEANUP',
      refId: previewGroupId.value,
      keepStrategy: keepStrategy.value
    })
    previewVisible.value = false
    ElMessage.success(`计划 #${created.id} 已创建，请到「执行中心」执行`)
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function confirmCreateAndExecute(g: DuplicateGroup) {
  const kept = pickKept(g.members, keepStrategy.value)
  if (!kept) {
    ElMessage.warning('该组没有可保留的副本')
    return
  }
  try {
    await ElMessageBox.confirm(
      `按「${KEEP_STRATEGY_LABELS[keepStrategy.value]}」将保留：${kept.path}\n` +
        `其余 ${g.members.length - 1} 个副本移入安全区（可撤销）。确认？`,
      '创建并执行清理计划',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    const { data: plan } = await api.createPlan({
      kind: 'DUPLICATE_CLEANUP',
      refId: g.id,
      keepStrategy: keepStrategy.value
    })
    const { data: executed } = await api.execute(plan.id)
    ElMessage.success(`计划 #${executed.id}：${planStatusMeta(executed.status).label}`)
    if (selectedScanId.value) await selectScan(selectedScanId.value)
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

function exportCsv() {
  if (!selectedScanId.value) return
  window.open(`/api/scans/${selectedScanId.value}/duplicates/export`)
}

function isKeptMember(g: DuplicateGroup, path: string): boolean {
  return pickKept(g.members, keepStrategy.value)?.path === path
}

refreshScans()

defineExpose({ refresh: refreshScans })
</script>

<template>
  <div class="ark-section-gap">
    <!-- 顶部指令舱 -->
    <section class="ark-card command-bar">
      <div class="command-row">
        <div class="command-input-wrap">
          <el-input
            v-model="rootPath"
            class="ark-mono-input"
            placeholder="输入要扫描的本地目录路径，如 ~/Downloads 或 D:/Media"
            clearable
            @keyup.enter="startScan"
          >
            <template #prefix>
              <FolderOpen :size="15" :stroke-width="1.75" aria-hidden="true" />
            </template>
          </el-input>
        </div>
        <el-button type="primary" @click="startScan">
          <Play :size="14" :stroke-width="2" style="margin-right: 6px" aria-hidden="true" />
          开始扫描
        </el-button>
      </div>
      <div class="quick-chips">
        <span class="chip-caption">快捷目录</span>
        <button
          v-for="d in quickDirs"
          :key="d"
          type="button"
          class="path-chip ark-mono"
          @click="rootPath = d; startScan()"
        >
          {{ d }}
        </button>
      </div>
    </section>

    <!-- SSE 实时三阶段流水线面板 -->
    <section v-if="isPipelineVisible" class="ark-card pipeline-card">
      <div class="pipeline-head">
        <div class="pipeline-title-group">
          <span
            class="ark-pill"
            :class="[
              isPipelineRunning
                ? 'tone-primary is-pulse'
                : ssePhase === 'DONE'
                  ? 'tone-green'
                  : ssePhase === 'FAILED'
                    ? 'tone-red'
                    : 'tone-muted'
            ]"
          >
            <span class="ark-pill-dot" />
            {{
              isPipelineRunning
                ? `实时扫描 #${activeScanId}`
                : ssePhase === 'DONE'
                  ? `扫描 #${activeScanId} 已完成`
                  : ssePhase === 'CANCELLED'
                    ? `扫描 #${activeScanId} 已取消`
                    : `扫描 #${activeScanId} 失败`
            }}
          </span>
          <span class="pipeline-counter ark-mono">
            已索引 <strong>{{ sseCount.toLocaleString() }}</strong> 项
            <template v-if="sseSuspected > 0">
              · 疑似组 <strong>{{ sseSuspected }}</strong>
            </template>
            <template v-if="sseConfirmedIndex > 0">
              · 已确认 <strong>{{ sseConfirmedIndex }}</strong><span v-if="sseConfirmedTotal">/{{ sseConfirmedTotal }}</span>
            </template>
          </span>
        </div>
        <el-button v-if="isPipelineRunning" size="small" type="danger" plain @click="cancelActiveScan">
          <Square :size="12" :stroke-width="2" style="margin-right: 5px" aria-hidden="true" />
          取消扫描
        </el-button>
      </div>

      <div class="pipeline-steps">
        <div class="pipe-step" :class="{ 'is-active': stageIndex === 0, 'is-done': stageIndex > 0 }">
          <span class="step-idx ark-mono">01</span>
          <span class="step-name">索引建档</span>
        </div>
        <span class="pipe-sep" aria-hidden="true" />
        <div class="pipe-step" :class="{ 'is-active': stageIndex === 1, 'is-done': stageIndex > 1 }">
          <span class="step-idx ark-mono">02</span>
          <span class="step-name">头中尾抽样分桶</span>
        </div>
        <span class="pipe-sep" aria-hidden="true" />
        <div class="pipe-step" :class="{ 'is-active': stageIndex === 2, 'is-done': stageIndex > 2 }">
          <span class="step-idx ark-mono">03</span>
          <span class="step-name">SHA-256 指纹确认</span>
        </div>
      </div>

      <div v-if="sseCurrent" class="pipeline-path ark-mono" :title="sseCurrent">
        {{ sseCurrent }}
      </div>
    </section>

    <!-- 扫描批次表 -->
    <section class="ark-card">
      <div class="ark-card-head">
        <h2 class="ark-card-title">扫描批次记录</h2>
        <span class="ark-mono meta-subtle">共 {{ scans.length }} 条</span>
      </div>

      <div v-if="loadingScans && scans.length === 0" class="ark-section-gap">
        <div v-for="i in 3" :key="i" class="ark-skeleton" style="height: 36px" />
      </div>

      <el-table
        v-else-if="scans.length > 0"
        :data="scans"
        size="small"
        highlight-current-row
        :current-row-key="selectedScanId"
        row-key="id"
        @current-change="(row: ScanRow | undefined) => row && selectScan(row.id)"
      >
        <el-table-column prop="id" label="#" width="64">
          <template #default="{ row }">
            <span class="ark-mono">#{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="rootPath" label="根目录" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="ark-mono">{{ row.rootPath }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <span
              class="ark-pill"
              :class="[`tone-${scanStatusMeta(row.status).tone}`, { 'is-pulse': scanStatusMeta(row.status).pulse }]"
            >
              <span class="ark-pill-dot" />
              {{ scanStatusMeta(row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="扫描统计" width="220">
          <template #default="{ row }">
            <span v-if="statsOf(row)" class="ark-mono stat-cell">
              {{ (statsOf(row)?.files ?? 0).toLocaleString() }} 文件 · 可释放
              <strong>{{ fmtSize(statsOf(row)?.reclaimableBytes ?? 0) }}</strong>
            </span>
            <span v-else class="meta-subtle">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" align="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click.stop="rescan(row)">
              <RotateCcw :size="13" :stroke-width="1.8" style="margin-right: 4px" aria-hidden="true" />
              重扫
            </el-button>
            <el-button
              v-if="row.status === 'RUNNING'"
              size="small"
              text
              type="danger"
              @click.stop="cancelScan(row)"
            >
              取消
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-else class="ark-empty">
        <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
          <circle cx="30" cy="30" r="18" stroke="currentColor" stroke-width="1.8" stroke-opacity="0.7" />
          <path d="M43 43l11 11" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          <path d="M23 30h14M30 23v14" stroke="currentColor" stroke-width="1.6" stroke-opacity="0.45" stroke-linecap="round" />
        </svg>
        <h3 class="ark-empty-title">暂无扫描历史</h3>
        <p class="ark-empty-desc">在上方输入本地目录路径或点击快捷目录即可开始第一次扫描。</p>
      </div>
    </section>

    <!-- 重复文件组 Diff 对比卡 -->
    <section class="ark-card">
      <div class="ark-card-head">
        <div class="dup-head-left">
          <h2 class="ark-card-title">
            <CopyCheck :size="16" :stroke-width="1.8" aria-hidden="true" />
            已确认重复文件组
          </h2>
          <span v-if="selectedScanId" class="ark-pill tone-muted ark-mono">
            扫描 #{{ selectedScanId }}
          </span>
          <span v-if="groups.length > 0" class="ark-pill tone-green ark-mono">
            {{ groups.length }} 组 · 可释放 {{ fmtSize(totalReclaimable) }}
          </span>
        </div>

        <div class="dup-tools">
          <template v-if="groups.length > 0">
            <span class="tool-label">保留策略</span>
            <el-select v-model="keepStrategy" size="small" style="width: 150px">
              <el-option v-for="(label, s) in KEEP_STRATEGY_LABELS" :key="s" :value="s" :label="label" />
            </el-select>
          </template>
          <el-button v-if="selectedScanId" size="small" @click="exportCsv">
            <Download :size="13" :stroke-width="1.8" style="margin-right: 5px" aria-hidden="true" />
            导出 CSV
          </el-button>
          <el-button v-if="groups.length > 1" type="danger" size="small" @click="cleanAll">
            <Trash2 :size="13" :stroke-width="1.8" style="margin-right: 5px" aria-hidden="true" />
            一键清理全部（{{ totalCleanableCount }} 个副本）
          </el-button>
        </div>
      </div>

      <div v-if="loadingGroups" class="ark-section-gap">
        <div v-for="i in 2" :key="i" class="ark-skeleton" style="height: 112px" />
      </div>

      <div v-else-if="groups.length === 0" class="ark-empty">
        <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
          <rect x="12" y="14" width="28" height="34" rx="6" stroke="currentColor" stroke-width="1.7" stroke-opacity="0.45" />
          <rect x="24" y="20" width="28" height="34" rx="6" stroke="currentColor" stroke-width="1.8" />
          <path d="M32 37l4 4 9-9" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <h3 class="ark-empty-title">当前扫描无确认重复文件</h3>
        <p class="ark-empty-desc">所有已索引文件内容指纹唯一，或扫描尚未结束。</p>
      </div>

      <div v-else class="diff-list">
        <article v-for="g in groups" :key="g.id" class="diff-card">
          <div class="diff-card-head">
            <div class="diff-meta">
              <span class="ark-mono diff-id">组 #{{ g.id }}</span>
              <span class="meta-subtle">{{ g.members.length }} 个副本</span>
              <span class="meta-subtle">·</span>
              <span class="ark-mono diff-size">共 {{ fmtSize(g.totalSize) }}</span>
              <span v-if="g.hash" class="hash-chip ark-mono" :title="g.hash">
                SHA {{ g.hash.slice(0, 10) }}
              </span>
            </div>
            <div class="diff-actions">
              <el-button size="small" @click="previewGroup(g)">
                <Eye :size="13" :stroke-width="1.8" style="margin-right: 4px" aria-hidden="true" />
                预览计划
              </el-button>
              <el-button size="small" type="danger" @click="confirmCreateAndExecute(g)">
                创建并执行
              </el-button>
            </div>
          </div>

          <div class="diff-rows">
            <div
              v-for="m in g.members"
              :key="m.id"
              class="diff-row"
              :class="isKeptMember(g, m.path) ? 'is-keep' : 'is-quarantine'"
            >
              <div class="diff-row-badge">
                <span v-if="isKeptMember(g, m.path)" class="ark-pill tone-green" style="padding: 1px 8px; font-size: 11px">
                  <CheckCircle2 :size="11" :stroke-width="2" aria-hidden="true" />
                  保留
                </span>
                <span v-else class="ark-pill tone-muted" style="padding: 1px 8px; font-size: 11px">
                  <ShieldAlert :size="11" :stroke-width="2" aria-hidden="true" />
                  移入安全区
                </span>
              </div>

              <div class="diff-row-path ark-mono" :title="m.path">
                <span class="path-dir">{{ splitPath(m.path).dir }}</span>
                <strong class="path-name">{{ splitPath(m.path).name }}</strong>
              </div>

              <div class="diff-row-stats ark-mono">
                <span>{{ fmtSize(m.size) }}</span>
                <span class="stat-time">{{ fmtTime(m.mtime) }}</span>
              </div>
            </div>
          </div>
        </article>
      </div>
    </section>

    <!-- 计划预览弹窗 -->
    <el-dialog v-model="previewVisible" title="计划预览（预检模拟，不修改磁盘）" width="min(760px, 92vw)">
      <p class="preview-desc ark-mono">{{ preview?.description }}</p>
      <el-table :data="preview?.operations ?? []" size="small" max-height="360">
        <el-table-column label="操作类型" width="120">
          <template #default="{ row }">{{ opTypeLabel(row.type) }}</template>
        </el-table-column>
        <el-table-column prop="src" label="源路径" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="ark-mono">{{ row.src }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="dst" label="目标路径" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="ark-mono">{{ row.dst ?? '安全区隔离目录' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="预检状态" width="108">
          <template #default="{ row }">
            <span class="ark-pill" :class="`tone-${opStatusMeta(row.status).tone}`">
              <span class="ark-pill-dot" />
              {{ opStatusMeta(row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="error" label="预检说明" show-overflow-tooltip />
      </el-table>
      <template #footer>
        <el-button @click="previewVisible = false">关闭</el-button>
        <el-button type="primary" @click="createPlanFromPreview">创建计划</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.command-bar {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.command-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.command-input-wrap {
  flex: 1;
  min-width: 240px;
}

.ark-mono-input :deep(.el-input__inner) {
  font-family: var(--ark-font-mono);
  font-size: 13px;
}

.quick-chips {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.chip-caption {
  font-size: 12px;
  color: var(--ark-text-3);
}

.path-chip {
  padding: 3px 10px;
  border-radius: 999px;
  border: 1px solid var(--ark-border-strong);
  background: var(--ark-surface-2);
  color: var(--ark-text-2);
  font-size: 12px;
  cursor: pointer;
  transition: border-color 0.15s var(--ark-ease), color 0.15s var(--ark-ease), background-color 0.15s var(--ark-ease);
}

.path-chip:hover {
  border-color: var(--ark-primary-border);
  background: var(--ark-primary-tint);
  color: var(--ark-primary-bright);
}

.pipeline-card {
  border-color: var(--ark-primary-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.pipeline-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.pipeline-title-group {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.pipeline-counter {
  font-size: 12.5px;
  color: var(--ark-text-2);
}

.pipeline-counter strong {
  color: var(--ark-ink);
}

.pipeline-steps {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.pipe-step {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 12px;
  border-radius: 8px;
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
  color: var(--ark-text-3);
  font-size: 12.5px;
  font-weight: 600;
}

.pipe-step.is-active {
  background: var(--ark-primary-tint);
  border-color: var(--ark-primary-border);
  color: var(--ark-primary-bright);
}

.pipe-step.is-done {
  background: var(--ark-green-tint);
  border-color: var(--ark-green-border);
  color: var(--ark-green);
}

.step-idx {
  font-size: 11px;
  opacity: 0.85;
}

.pipe-sep {
  flex: 1;
  min-width: 16px;
  height: 1px;
  background: var(--ark-border-strong);
}

.pipeline-path {
  font-size: 12px;
  color: var(--ark-text-2);
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
  border-radius: 6px;
  padding: 6px 10px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.meta-subtle {
  font-size: 12px;
  color: var(--ark-text-3);
}

.stat-cell {
  font-size: 12px;
  color: var(--ark-text-2);
}

.stat-cell strong {
  color: var(--ark-green);
}

.dup-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.dup-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.tool-label {
  font-size: 12px;
  color: var(--ark-text-2);
}

.diff-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.diff-card {
  border-radius: 10px;
  border: 1px solid var(--ark-border);
  background: var(--ark-surface-2);
  overflow: hidden;
}

.diff-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-bottom: 1px solid var(--ark-border);
}

.diff-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.diff-id {
  font-size: 13px;
  font-weight: 700;
  color: var(--ark-ink);
}

.diff-size {
  font-size: 12.5px;
  color: var(--ark-text-2);
}

.hash-chip {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 5px;
  background: var(--ark-surface);
  border: 1px solid var(--ark-border);
  color: var(--ark-text-3);
}

.diff-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.diff-rows {
  display: flex;
  flex-direction: column;
}

.diff-row {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  padding: 9px 14px;
  border-left: 3px solid transparent;
  border-bottom: 1px solid var(--ark-border);
}

.diff-row:last-child {
  border-bottom: none;
}

.diff-row.is-keep {
  border-left-color: var(--ark-green);
  background: var(--ark-green-tint);
}

.diff-row.is-quarantine {
  opacity: 0.86;
}

.diff-row-path {
  font-size: 12.5px;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.path-dir {
  color: var(--ark-text-3);
}

.path-name {
  color: var(--ark-ink);
  font-weight: 650;
}

.diff-row-stats {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  font-size: 12px;
  color: var(--ark-text-2);
  white-space: nowrap;
}

.stat-time {
  color: var(--ark-text-3);
}

.preview-desc {
  margin: 0 0 12px;
  font-size: 12.5px;
  color: var(--ark-text-2);
  word-break: break-all;
}

@media (max-width: 720px) {
  .diff-row {
    grid-template-columns: 1fr;
    gap: 6px;
  }

  .diff-row-path {
    white-space: normal;
    word-break: break-all;
  }
}
</style>
