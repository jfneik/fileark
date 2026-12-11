<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { RotateCcw, ShieldCheck, Trash2 } from 'lucide-vue-next'
import { api, errText } from '../api'
import { fmtSize, fmtTime } from '../utils'
import { splitPath } from '../status'
import type { QuarantineItem } from '../types'

const items = ref<QuarantineItem[]>([])
const loading = ref(true)

function daysLeft(item: QuarantineItem): number {
  return Math.max(0, Math.ceil((new Date(item.purgeAfter).getTime() - Date.now()) / 86400000))
}

const expiredCount = computed(() => items.value.filter(i => daysLeft(i) <= 0).length)
const totalBytes = computed(() => items.value.reduce((sum, i) => sum + i.size, 0))

async function refresh() {
  loading.value = true
  try {
    items.value = (await api.quarantine()).data
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

async function restore(item: QuarantineItem) {
  try {
    await ElMessageBox.confirm(`将文件恢复至原路径：${item.originalPath}？`, '恢复文件', { type: 'info' })
  } catch {
    return
  }
  try {
    await api.restore(item.id)
    ElMessage.success('文件已恢复至原路径')
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

async function purge(item: QuarantineItem) {
  try {
    await ElMessageBox.confirm(`彻底删除「${item.originalPath}」？此操作不可撤销！`, '危险操作', { type: 'error' })
    await ElMessageBox.confirm('二次确认：文件将从磁盘永久物理删除。', '二次确认', { type: 'error' })
  } catch {
    return
  }
  try {
    await api.purge(item.id)
    ElMessage.success('已物理清除')
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

async function purgeExpired() {
  try {
    await ElMessageBox.confirm(
      `将物理删除全部 ${expiredCount.value} 个已到期文件，不可恢复。确认？`,
      '清理已到期项目',
      { type: 'error' }
    )
  } catch {
    return
  }
  try {
    const { data } = await api.purgeExpired()
    ElMessage.success(`已清理 ${data.purged} 个到期文件`)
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
    <!-- 安全区摘要栏 -->
    <section class="ark-card summary-bar">
      <div class="summary-left">
        <span class="shield-badge" aria-hidden="true">
          <ShieldCheck :size="18" :stroke-width="1.9" />
        </span>
        <div class="summary-copy">
          <strong>30 天隔离缓冲区</strong>
          <span class="ark-mono">
            共 {{ items.length }} 项 · 占用 {{ fmtSize(totalBytes) }}
            <template v-if="expiredCount > 0"> · {{ expiredCount }} 项已到期</template>
          </span>
        </div>
      </div>

      <el-button v-if="expiredCount > 0" type="danger" @click="purgeExpired">
        <Trash2 :size="14" :stroke-width="1.9" style="margin-right: 6px" aria-hidden="true" />
        清理已到期项目（{{ expiredCount }}）
      </el-button>
    </section>

    <section class="ark-card">
      <div v-if="loading && items.length === 0" class="ark-section-gap">
        <div v-for="i in 3" :key="i" class="ark-skeleton" style="height: 40px" />
      </div>

      <el-table v-else-if="items.length > 0" :data="items" size="small">
        <el-table-column label="原始路径" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="ark-mono path-cell">
              <span class="path-dir">{{ splitPath(row.originalPath).dir }}</span>
              <strong class="path-name">{{ splitPath(row.originalPath).name }}</strong>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="96">
          <template #default="{ row }">
            <span class="ark-mono">{{ fmtSize(row.size) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="保护期状态" width="118">
          <template #default="{ row }">
            <span
              class="ark-pill ark-mono"
              :class="daysLeft(row) <= 0 ? 'tone-red' : daysLeft(row) <= 3 ? 'tone-amber' : 'tone-green'"
            >
              <span class="ark-pill-dot" />
              {{ daysLeft(row) <= 0 ? '已到期' : `剩余 ${daysLeft(row)} 天` }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="隔离时间" width="144">
          <template #default="{ row }">
            <span class="ark-mono time-cell">{{ fmtTime(row.quarantinedAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="176" align="right" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="success" plain @click="restore(row)">
              <RotateCcw :size="12" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
              恢复
            </el-button>
            <el-button size="small" type="danger" text @click="purge(row)">彻底删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-else class="ark-empty">
        <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
          <path d="M32 10l18 7v14c0 11.5-7.6 20.6-18 23-10.4-2.4-18-11.5-18-23V17l18-7z" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
          <path d="M24 32l5 5 11-11" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <h3 class="ark-empty-title">安全区当前为空</h3>
        <p class="ark-empty-desc">
          所有删除操作都会先隔离至此处保留 30 天，绝不直接物理抹除；随时可一键无损恢复至原目录。
        </p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.summary-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.summary-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.shield-badge {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--ark-green);
  background: var(--ark-green-tint);
  border: 1px solid var(--ark-green-border);
  flex-shrink: 0;
}

.summary-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.summary-copy strong {
  font-size: 14px;
  color: var(--ark-ink);
}

.summary-copy span {
  font-size: 12px;
  color: var(--ark-text-2);
}

.path-cell {
  font-size: 12.5px;
}

.path-dir {
  color: var(--ark-text-3);
}

.path-name {
  color: var(--ark-ink);
  font-weight: 600;
}

.time-cell {
  font-size: 12px;
  color: var(--ark-text-2);
}
</style>
