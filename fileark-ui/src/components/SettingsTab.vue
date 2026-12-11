<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Info, Plus, Save, SlidersHorizontal, Trash2 } from 'lucide-vue-next'
import { api, errText } from '../api'

interface SettingRow {
  key: string
  value: string
}

const KNOWN_HINTS: Record<string, string> = {
  'scan.excludes': '扫描排除目录名（逗号分隔），例如 node_modules,.git,target',
  'similar.threshold': '相似图片检测默认汉明距离阈值（推荐 8–12）',
  'watch.dirs': '已持久化的目录监控绑定路径（由目录监控页自动维护）'
}

const rows = ref<SettingRow[]>([])
const loading = ref(true)
const saving = ref(false)
const newKey = ref('')
const newValue = ref('')

async function refresh() {
  loading.value = true
  try {
    const all = (await api.settings()).data
    rows.value = Object.entries(all).map(([key, value]) => ({ key, value }))
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

async function save() {
  const kv: Record<string, string> = {}
  rows.value.forEach(r => {
    const k = r.key.trim()
    if (k) kv[k] = r.value
  })
  saving.value = true
  try {
    await api.saveSettings(kv)
    ElMessage.success('偏好设置已保存')
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    saving.value = false
  }
  await refresh()
}

function add() {
  const k = newKey.value.trim()
  if (!k) {
    ElMessage.warning('请输入配置键名')
    return
  }
  const existing = rows.value.find(r => r.key === k)
  if (existing) {
    existing.value = newValue.value
  } else {
    rows.value.push({ key: k, value: newValue.value })
  }
  newKey.value = ''
  newValue.value = ''
}

async function removeRow(row: SettingRow) {
  try {
    await ElMessageBox.confirm(
      `删除覆盖项「${row.key}」？删除后运行时将回退至 application.yml 的默认配置。`,
      '删除偏好设置',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await api.deleteSetting(row.key)
    ElMessage.success('已删除设置项')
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
    <div class="ark-info-strip">
      <Info :size="15" :stroke-width="1.8" aria-hidden="true" />
      <span>
        运行时行为默认读取 <code class="ark-mono">application.yml</code>，以下键值用于本地持久化覆盖。常用键：<code class="ark-mono">scan.excludes</code>、<code class="ark-mono">similar.threshold</code>。
      </span>
    </div>

    <!-- 分组偏好卡 -->
    <section class="ark-card">
      <div class="ark-card-head">
        <h2 class="ark-card-title">
          <SlidersHorizontal :size="16" :stroke-width="1.8" aria-hidden="true" />
          运行时覆盖参数
        </h2>
        <el-button type="primary" size="small" :loading="saving" @click="save">
          <Save :size="13" :stroke-width="1.9" style="margin-right: 5px" aria-hidden="true" />
          保存全部修改
        </el-button>
      </div>

      <div v-if="loading && rows.length === 0" class="ark-section-gap">
        <div v-for="i in 2" :key="i" class="ark-skeleton" style="height: 54px" />
      </div>

      <div v-else-if="rows.length > 0" class="pref-list">
        <div v-for="row in rows" :key="row.key" class="pref-row">
          <div class="pref-info">
            <span class="pref-key ark-mono">{{ row.key }}</span>
            <span class="pref-desc">{{ KNOWN_HINTS[row.key] ?? '自定义运行覆盖项' }}</span>
          </div>
          <div class="pref-control">
            <el-input v-model="row.value" class="ark-mono-input" size="small" />
            <el-button size="small" type="danger" text aria-label="删除设置项" @click="removeRow(row)">
              <Trash2 :size="14" :stroke-width="1.8" aria-hidden="true" />
            </el-button>
          </div>
        </div>
      </div>

      <div v-else class="ark-empty" style="padding: 28px 20px">
        <h3 class="ark-empty-title">当前未设置覆盖项</h3>
        <p class="ark-empty-desc" style="margin-bottom: 0">所有参数均沿用内置默认值，可在下方新增覆盖键值。</p>
      </div>
    </section>

    <!-- 新增配置卡 -->
    <section class="ark-card">
      <div class="ark-card-head">
        <h2 class="ark-card-title">新增覆盖键值</h2>
      </div>
      <div class="add-row">
        <el-input v-model="newKey" class="ark-mono-input" placeholder="配置键，例如 scan.excludes" style="max-width: 260px" />
        <el-input
          v-model="newValue"
          class="ark-mono-input"
          placeholder="配置值，例如 node_modules,.git"
          style="flex: 1; min-width: 200px"
          @keyup.enter="add"
        />
        <el-button @click="add">
          <Plus :size="14" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
          加入列表
        </el-button>
        <el-button type="primary" :loading="saving" @click="save">
          <Save :size="14" :stroke-width="1.9" style="margin-right: 5px" aria-hidden="true" />
          保存全部
        </el-button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.pref-list {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--ark-border);
  border-radius: 10px;
  overflow: hidden;
}

.pref-row {
  display: grid;
  grid-template-columns: minmax(200px, 1fr) minmax(240px, 1.2fr);
  align-items: center;
  gap: 16px;
  padding: 13px 16px;
  background: var(--ark-surface-2);
  border-bottom: 1px solid var(--ark-border);
}

.pref-row:last-child {
  border-bottom: none;
}

.pref-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.pref-key {
  font-size: 13px;
  font-weight: 650;
  color: var(--ark-ink);
  word-break: break-all;
}

.pref-desc {
  font-size: 12px;
  color: var(--ark-text-3);
}

.pref-control {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ark-mono-input :deep(.el-input__inner) {
  font-family: var(--ark-font-mono);
  font-size: 12.5px;
}

.add-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

@media (max-width: 720px) {
  .pref-row {
    grid-template-columns: 1fr;
    gap: 8px;
  }
}
</style>
