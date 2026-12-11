<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { AlertTriangle, ArrowRight, CheckCircle2, Eye, Play, Undo2 } from 'lucide-vue-next'
import { api, errText } from '../api'
import { fmtTime } from '../utils'
import { opStatusMeta, opTypeLabel, planStatusMeta } from '../status'
import type { Plan, PlanRow } from '../types'

const plans = ref<PlanRow[]>([])
const loading = ref(true)
const detail = ref<Plan | null>(null)
const detailVisible = ref(false)

const reviewPlans = computed(() => plans.value.filter(p => p.status === 'NEEDS_REVIEW'))

async function refresh() {
  loading.value = true
  try {
    plans.value = (await api.plans()).data
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

async function openDetail(row: Pick<PlanRow, 'id'>) {
  try {
    detail.value = (await api.plan(row.id)).data
    detailVisible.value = true
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function execute(row: Pick<PlanRow, 'id'>) {
  try {
    await ElMessageBox.confirm(`执行计划 #${row.id}？执行中若发生异常将自动逆序回滚。`, '确认执行', { type: 'warning' })
  } catch {
    return
  }
  try {
    const { data } = await api.execute(row.id)
    ElMessage.success(`执行结果：${planStatusMeta(data.status).label}`)
    if (detailVisible.value && detail.value?.id === row.id) {
      detail.value = data
    }
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

async function rollback(row: Pick<PlanRow, 'id'>) {
  try {
    await ElMessageBox.confirm(`撤销计划 #${row.id}？所有文件将按 WAL 日志逆序恢复至执行前位置。`, '确认回滚', { type: 'warning' })
  } catch {
    return
  }
  try {
    const { data } = await api.rollback(row.id)
    ElMessage.success(`回滚结果：${planStatusMeta(data.status).label}`)
    if (detailVisible.value && detail.value?.id === row.id) {
      detail.value = data
    }
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

async function ackReview(row: Pick<PlanRow, 'id'>) {
  try {
    await ElMessageBox.confirm(
      '标记「已复核闭环」表示你已核对事务审计明细中的磁盘状态矛盾并处理完毕，此后该计划不再告警。确认？',
      '标记已人工复核',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    const { data } = await api.ackReview(row.id)
    ElMessage.success(`计划 #${row.id} 已标记复核闭环`)
    if (detailVisible.value && detail.value?.id === row.id) {
      detail.value = data
    }
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

refresh()

defineExpose({ refresh })
</script>

<template>
  <div class="ark-section-gap">
    <!-- 待人工复核醒目告警 -->
    <section v-if="reviewPlans.length > 0" class="ark-callout tone-amber">
      <div class="ark-callout-body">
        <AlertTriangle :size="18" :stroke-width="1.9" aria-hidden="true" />
        <span>
          检测到 <strong class="ark-mono">{{ reviewPlans.length }}</strong> 个「待人工复核」计划：崩溃恢复或回滚时发现磁盘状态与撤销日志存在冲突，请打开事务审计核对后点击「标记已复核」闭环。
        </span>
      </div>
      <el-button size="small" type="warning" @click="openDetail(reviewPlans[0])">
        立即审计 #{{ reviewPlans[0].id }}
      </el-button>
    </section>

    <section class="ark-card">
      <div class="ark-card-head">
        <h2 class="ark-card-title">文件系统事务计划</h2>
        <span class="ark-mono meta-subtle">共 {{ plans.length }} 条事务记录</span>
      </div>

      <div v-if="loading && plans.length === 0" class="ark-section-gap">
        <div v-for="i in 3" :key="i" class="ark-skeleton" style="height: 40px" />
      </div>

      <el-table v-else-if="plans.length > 0" :data="plans" size="small">
        <el-table-column prop="id" label="#" width="68">
          <template #default="{ row }">
            <span class="ark-mono">#{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="计划描述" min-width="200" show-overflow-tooltip />
        <el-table-column label="事务状态" width="124">
          <template #default="{ row }">
            <span
              class="ark-pill"
              :class="[`tone-${planStatusMeta(row.status).tone}`, { 'is-pulse': planStatusMeta(row.status).pulse }]"
            >
              <span class="ark-pill-dot" />
              {{ planStatusMeta(row.status).label }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="144">
          <template #default="{ row }">
            <span class="ark-mono time-cell">{{ fmtTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="error" label="异常摘要" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.error" class="err-cell">{{ row.error }}</span>
            <span v-else class="meta-subtle">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="right" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openDetail(row)">
              <Eye :size="13" :stroke-width="1.8" style="margin-right: 4px" aria-hidden="true" />
              审计
            </el-button>
            <el-button v-if="row.status === 'PLANNED'" size="small" type="primary" @click="execute(row)">
              <Play :size="12" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
              执行
            </el-button>
            <el-button v-if="row.status === 'EXECUTED'" size="small" type="warning" @click="rollback(row)">
              <Undo2 :size="12" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
              撤销
            </el-button>
            <el-button v-if="row.status === 'NEEDS_REVIEW'" size="small" type="danger" @click="ackReview(row)">
              <CheckCircle2 :size="12" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
              已复核
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-else class="ark-empty">
        <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
          <circle cx="18" cy="32" r="5" stroke="currentColor" stroke-width="1.8" />
          <circle cx="46" cy="32" r="5" stroke="currentColor" stroke-width="1.8" />
          <path d="M23 32h18" stroke="currentColor" stroke-width="1.8" stroke-dasharray="3 3" />
          <rect x="8" y="14" width="48" height="36" rx="8" stroke="currentColor" stroke-width="1.5" stroke-opacity="0.3" />
        </svg>
        <h3 class="ark-empty-title">暂无事务执行计划</h3>
        <p class="ark-empty-desc">
          在「扫描查重」或「规则管理」中创建的整理与清理计划将在此受 WAL 撤销日志保护执行。
        </p>
      </div>
    </section>

    <!-- 事务审计台弹窗 -->
    <el-dialog v-model="detailVisible" width="min(860px, 92vw)">
      <template #header>
        <div class="audit-dialog-head">
          <span class="audit-title ark-mono">事务审计台 · 计划 #{{ detail?.id }}</span>
          <span
            v-if="detail"
            class="ark-pill"
            :class="[`tone-${planStatusMeta(detail.status).tone}`, { 'is-pulse': planStatusMeta(detail.status).pulse }]"
          >
            <span class="ark-pill-dot" />
            {{ planStatusMeta(detail.status).label }}
          </span>
        </div>
      </template>

      <p v-if="detail?.description" class="audit-desc">{{ detail.description }}</p>

      <div v-if="detail?.error" class="ark-callout tone-red" style="margin-bottom: 14px">
        <div class="ark-callout-body">
          <AlertTriangle :size="16" :stroke-width="2" aria-hidden="true" />
          <span>{{ detail.error }}</span>
        </div>
      </div>

      <div class="audit-ops">
        <div v-for="op in detail?.operations ?? []" :key="op.id" class="audit-op-row">
          <div class="audit-op-top">
            <div class="audit-op-meta">
              <span class="ark-mono op-id">#{{ op.id }}</span>
              <span class="op-type-tag">{{ opTypeLabel(op.type) }}</span>
            </div>
            <span class="ark-pill" :class="`tone-${opStatusMeta(op.status).tone}`">
              <span class="ark-pill-dot" />
              {{ opStatusMeta(op.status).label }}
            </span>
          </div>

          <div class="audit-path-flow ark-mono">
            <span class="flow-src" :title="op.src">{{ op.src }}</span>
            <ArrowRight :size="14" :stroke-width="2" class="flow-arrow" aria-hidden="true" />
            <span class="flow-dst" :title="op.dst ?? '安全区隔离目录'">
              {{ op.dst ?? '安全区隔离目录（30 天可恢复）' }}
            </span>
          </div>

          <div v-if="op.error" class="audit-op-err">{{ op.error }}</div>
        </div>
      </div>

      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button v-if="detail?.status === 'PLANNED'" type="primary" @click="execute(detail)">
          执行该计划
        </el-button>
        <el-button v-if="detail?.status === 'EXECUTED'" type="warning" @click="rollback(detail)">
          逆序回滚
        </el-button>
        <el-button v-if="detail?.status === 'NEEDS_REVIEW'" type="danger" @click="ackReview(detail)">
          标记已复核闭环
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.meta-subtle {
  font-size: 12px;
  color: var(--ark-text-3);
}

.time-cell {
  font-size: 12px;
  color: var(--ark-text-2);
}

.err-cell {
  font-size: 12px;
  color: var(--ark-red);
}

.audit-dialog-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.audit-title {
  font-size: 15px;
  font-weight: 700;
  color: var(--ark-ink);
}

.audit-desc {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--ark-text-2);
}

.audit-ops {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 440px;
  overflow-y: auto;
  padding-right: 4px;
}

.audit-op-row {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.audit-op-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.audit-op-meta {
  display: flex;
  align-items: center;
  gap: 8px;
}

.op-id {
  font-size: 11.5px;
  color: var(--ark-text-3);
}

.op-type-tag {
  font-size: 12px;
  font-weight: 600;
  color: var(--ark-ink);
}

.audit-path-flow {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-all;
}

.flow-src {
  color: var(--ark-text-2);
}

.flow-arrow {
  color: var(--ark-primary-bright);
  flex-shrink: 0;
}

.flow-dst {
  color: var(--ark-ink);
  font-weight: 600;
}

.audit-op-err {
  font-size: 12px;
  color: var(--ark-red);
}
</style>
