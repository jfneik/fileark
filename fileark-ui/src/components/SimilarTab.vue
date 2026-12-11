<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ImageOff, Images, Info, ScanSearch, ZoomIn } from 'lucide-vue-next'
import { api, errText } from '../api'
import { fmtSize } from '../utils'
import { splitPath } from '../status'
import type { FileEntry, ScanRow } from '../types'

const scans = ref<ScanRow[]>([])
const scanId = ref<number>()
const threshold = ref(10)
const groups = ref<FileEntry[][]>([])
const loading = ref(false)
const hasDetected = ref(false)

async function refreshScans() {
  try {
    scans.value = (await api.listScans()).data.filter(s => s.status === 'DONE')
  } catch (e) {
    ElMessage.error(errText(e))
    return
  }
  if (scanId.value == null && scans.value.length > 0) {
    scanId.value = scans.value[0].id
  }
}

async function detect() {
  if (!scanId.value) {
    ElMessage.warning('请先完成一次扫描（相似图片检测基于扫描索引）')
    return
  }
  loading.value = true
  hasDetected.value = true
  try {
    const { data } = await api.similar(scanId.value, threshold.value)
    groups.value = data
    if (data.length === 0) {
      ElMessage.info('未发现相似图片（可尝试调大阈值，建议 8–12）')
    }
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

refreshScans()

defineExpose({ refresh: refreshScans })
</script>

<template>
  <div class="ark-section-gap">
    <!-- 检测控制舱 -->
    <section class="ark-card control-dock">
      <div class="control-grid">
        <div class="ctrl-field ctrl-scan">
          <label class="ctrl-label">基于已完成扫描</label>
          <el-select v-model="scanId" placeholder="选择一次已完成的扫描" style="width: 100%">
            <el-option
              v-for="s in scans"
              :key="s.id"
              :value="s.id"
              :label="`#${s.id} · ${s.rootPath}`"
            />
          </el-select>
        </div>

        <div class="ctrl-field ctrl-threshold">
          <div class="threshold-head">
            <label class="ctrl-label">汉明距离阈值</label>
            <span class="threshold-scale ark-mono">严格 4 ← 推荐 8–12 → 宽松 24</span>
          </div>
          <el-input-number v-model="threshold" :min="4" :max="24" style="width: 140px" />
        </div>

        <div class="ctrl-action">
          <el-button type="primary" :loading="loading" @click="detect">
            <ScanSearch :size="15" :stroke-width="1.8" style="margin-right: 6px" aria-hidden="true" />
            开始检测
          </el-button>
        </div>
      </div>

      <div class="ark-info-strip">
        <Info :size="15" :stroke-width="1.8" aria-hidden="true" />
        <span>
          对扫描索引中的图片计算 64-bit dHash 感知哈希，两两汉明距离 ≤ 阈值即通过并查集聚为相似组；阈值越小判定越严格。
        </span>
      </div>
    </section>

    <!-- 骨架加载 -->
    <section v-if="loading" class="ark-card">
      <div class="ark-skeleton" style="width: 180px; height: 16px; margin-bottom: 14px" />
      <div class="lightbox-grid">
        <div v-for="i in 4" :key="i" class="ark-skeleton" style="height: 186px" />
      </div>
    </section>

    <!-- 空态 -->
    <section v-else-if="groups.length === 0" class="ark-empty">
      <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
        <rect x="10" y="14" width="44" height="36" rx="7" stroke="currentColor" stroke-width="1.7" />
        <circle cx="24" cy="27" r="4" stroke="currentColor" stroke-width="1.7" />
        <path d="M14 44l12-11 9 8 7-6 8 9" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      <h3 class="ark-empty-title">
        {{ hasDetected ? '当前阈值下未发现相似图片' : '准备检索相似图片' }}
      </h3>
      <p class="ark-empty-desc">
        {{
          hasDetected
            ? '可适当调高汉明距离阈值（如 12–16）后重新检测，或切换其他扫描批次。'
            : '选择一次已完成的扫描并点击「开始检测」，以胶片灯箱视图对比相似照片。'
        }}
      </p>
    </section>

    <!-- 胶片灯箱网格 -->
    <section v-else class="ark-section-gap">
      <article v-for="(g, gi) in groups" :key="gi" class="ark-card">
        <div class="ark-card-head">
          <h2 class="ark-card-title">
            <Images :size="16" :stroke-width="1.8" aria-hidden="true" />
            相似组 #{{ gi + 1 }}
          </h2>
          <span class="ark-pill tone-primary ark-mono">{{ g.length }} 张相似图</span>
        </div>

        <div class="lightbox-grid">
          <div v-for="m in g" :key="m.id" class="film-card">
            <div class="film-frame">
              <el-image
                :src="api.thumbnailUrl(m.id)"
                fit="contain"
                class="film-image"
                :preview-src-list="g.map(x => api.thumbnailUrl(x.id))"
                :initial-index="g.findIndex(x => x.id === m.id)"
                preview-teleported
                lazy
              >
                <template #error>
                  <div class="film-fallback">
                    <ImageOff :size="22" :stroke-width="1.6" aria-hidden="true" />
                    <span>无法生成缩略图</span>
                  </div>
                </template>
              </el-image>
              <span class="zoom-badge" aria-hidden="true">
                <ZoomIn :size="13" :stroke-width="2" />
              </span>
            </div>
            <div class="film-info">
              <div class="film-name ark-mono" :title="m.path">{{ splitPath(m.path).name }}</div>
              <div class="film-dir ark-mono" :title="m.path">{{ splitPath(m.path).dir }}</div>
              <div class="film-meta ark-mono">
                <span>{{ fmtSize(m.size) }}</span>
                <span>{{ m.mtime?.slice(0, 10) ?? '—' }}</span>
              </div>
            </div>
          </div>
        </div>
      </article>
    </section>
  </div>
</template>

<style scoped>
.control-dock {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.control-grid {
  display: flex;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
}

.ctrl-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ctrl-scan {
  flex: 1;
  min-width: 240px;
}

.ctrl-threshold {
  min-width: 240px;
}

.threshold-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.ctrl-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--ark-text-2);
}

.threshold-scale {
  font-size: 11px;
  color: var(--ark-text-3);
}

.lightbox-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(196px, 1fr));
  gap: 14px;
}

.film-card {
  border-radius: 10px;
  border: 1px solid var(--ark-border);
  background: var(--ark-surface-2);
  overflow: hidden;
  transition: border-color 0.2s var(--ark-ease), transform 0.2s var(--ark-ease);
}

.film-card:hover {
  border-color: var(--ark-primary-border);
  transform: translateY(-2px);
}

.film-frame {
  position: relative;
  aspect-ratio: 4 / 3;
  overflow: hidden;
  background-image:
    linear-gradient(45deg, var(--ark-checker-a) 25%, transparent 25%),
    linear-gradient(-45deg, var(--ark-checker-a) 25%, transparent 25%),
    linear-gradient(45deg, transparent 75%, var(--ark-checker-a) 75%),
    linear-gradient(-45deg, transparent 75%, var(--ark-checker-a) 75%);
  background-color: var(--ark-checker-b);
  background-size: 16px 16px;
  background-position: 0 0, 0 8px, 8px -8px, -8px 0;
}

.film-image {
  width: 100%;
  height: 100%;
  display: block;
  transition: transform 0.25s var(--ark-ease);
}

.film-card:hover .film-image {
  transform: scale(1.04);
}

.zoom-badge {
  position: absolute;
  right: 8px;
  bottom: 8px;
  width: 26px;
  height: 26px;
  border-radius: 7px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--ark-overlay-badge);
  color: var(--ark-on-primary);
  border: 1px solid var(--ark-overlay-badge-border);
  opacity: 0;
  transition: opacity 0.18s var(--ark-ease);
  pointer-events: none;
}

.film-card:hover .zoom-badge {
  opacity: 1;
}

.film-fallback {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--ark-text-3);
  font-size: 11.5px;
}

.film-info {
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.film-name {
  font-size: 12.5px;
  font-weight: 650;
  color: var(--ark-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.film-dir {
  font-size: 11px;
  color: var(--ark-text-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.film-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 3px;
  font-size: 11.5px;
  color: var(--ark-text-2);
}
</style>
