<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { AlertTriangle, FolderOpen, Info, Play, Radar, SlidersHorizontal, Square } from 'lucide-vue-next'
import { api, errText } from '../api'
import type { WatchStatus } from '../types'

const emit = defineEmits<{
  (e: 'navigate', tab: 'rules'): void
}>()

const dirs = ref<WatchStatus[]>([])
const rulesEnabled = ref(false)
const newDir = ref('')
const loading = ref(true)

async function refresh() {
  loading.value = true
  try {
    const { data } = await api.watchStatus()
    dirs.value = data.active
    rulesEnabled.value = data.rulesEnabled
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

async function start() {
  if (!newDir.value.trim()) {
    ElMessage.warning('请输入要监控的目录')
    return
  }
  try {
    await api.startWatch(newDir.value.trim())
    ElMessage.success('目录监控已启动，新文件稳定后将按规则自动整理')
    newDir.value = ''
    await refresh()
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

async function stop(item: WatchStatus) {
  try {
    await ElMessageBox.confirm(`停止监控 ${item.dir}？已产生的整理计划不受影响。`, '停止监控', { type: 'warning' })
  } catch {
    return
  }
  try {
    await api.stopWatch(item.dir)
    ElMessage.success('已停止监控')
    await refresh()
  } catch (e) {
    ElMessage.error(errText(e))
  }
}

refresh()

defineExpose({ refresh })
</script>

<template>
  <div class="ark-section-gap">
    <section v-if="!loading && !rulesEnabled" class="ark-callout tone-amber">
      <div class="ark-callout-body">
        <AlertTriangle :size="17" :stroke-width="1.9" aria-hidden="true" />
        <span>当前尚未启用任何整理规则：守护监控已就绪但不会触发自动移动，请先前往「规则管理」启用规则。</span>
      </div>
      <el-button size="small" type="warning" @click="emit('navigate', 'rules')">
        <SlidersHorizontal :size="13" :stroke-width="1.9" style="margin-right: 5px" aria-hidden="true" />
        前往规则管理
      </el-button>
    </section>

    <section class="ark-card watch-dock">
      <div class="watch-row">
        <div class="watch-input-wrap">
          <el-input
            v-model="newDir"
            class="ark-mono-input"
            placeholder="输入要实时监听的目录路径，如 ~/Downloads"
            clearable
            @keyup.enter="start"
          >
            <template #prefix>
              <FolderOpen :size="15" :stroke-width="1.75" aria-hidden="true" />
            </template>
          </el-input>
        </div>
        <el-button type="primary" @click="start">
          <Play :size="14" :stroke-width="2" style="margin-right: 6px" aria-hidden="true" />
          启动监控
        </el-button>
      </div>

      <div class="ark-info-strip">
        <Info :size="15" :stroke-width="1.8" aria-hidden="true" />
        <span>
          守护流水线：WatchService 捕获文件创建/修改 → 500ms 防抖 → 双次大小采样确认写入完成 → 规则引擎求值 → 生成可回滚事务计划并执行。
        </span>
      </div>
    </section>

    <div v-if="loading && dirs.length === 0" class="ark-section-gap">
      <div v-for="i in 2" :key="i" class="ark-skeleton" style="height: 76px" />
    </div>

    <section v-else-if="dirs.length > 0" class="daemon-grid">
      <article v-for="item in dirs" :key="item.dir" class="ark-card daemon-card">
        <div class="daemon-main">
          <div class="daemon-top">
            <span class="ark-pill tone-green is-pulse">
              <span class="ark-pill-dot" />
              实时监听中
            </span>
            <span class="ark-pill" :class="rulesEnabled ? 'tone-primary' : 'tone-amber'">
              <span class="ark-pill-dot" />
              {{ rulesEnabled ? '已绑定启用规则' : '等待启用规则' }}
            </span>
          </div>
          <div class="daemon-path ark-mono" :title="item.dir">
            <Radar :size="15" :stroke-width="1.8" class="daemon-icon" aria-hidden="true" />
            <span>{{ item.dir }}</span>
          </div>
        </div>
        <el-button size="small" type="danger" plain @click="stop(item)">
          <Square :size="12" :stroke-width="2" style="margin-right: 5px" aria-hidden="true" />
          停止监控
        </el-button>
      </article>
    </section>

    <section v-else class="ark-empty">
      <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
        <circle cx="32" cy="32" r="20" stroke="currentColor" stroke-width="1.5" stroke-opacity="0.28" />
        <circle cx="32" cy="32" r="12" stroke="currentColor" stroke-width="1.6" stroke-opacity="0.55" />
        <circle cx="32" cy="32" r="3.5" fill="currentColor" />
        <path d="M32 32l14-10" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
      </svg>
      <h3 class="ark-empty-title">当前未监控任何目录</h3>
      <p class="ark-empty-desc">
        添加下载目录或收件箱目录后，FileArk 将在后台自动监听新落盘文件并按规则整理。
      </p>
    </section>
  </div>
</template>

<style scoped>
.watch-dock {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.watch-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.watch-input-wrap {
  flex: 1;
  min-width: 240px;
}

.ark-mono-input :deep(.el-input__inner) {
  font-family: var(--ark-font-mono);
  font-size: 13px;
}

.daemon-grid {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.daemon-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.daemon-main {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  flex: 1;
}

.daemon-top {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.daemon-path {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ark-ink);
  word-break: break-all;
}

.daemon-icon {
  color: var(--ark-green);
  flex-shrink: 0;
}
</style>
