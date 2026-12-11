<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import type { Component, ComponentPublicInstance } from 'vue'
import {
  GitCommitHorizontal,
  Images,
  LayoutDashboard,
  Menu,
  Moon,
  Radar,
  RefreshCw,
  ScanSearch,
  Settings,
  ShieldCheck,
  SlidersHorizontal,
  Sun,
  X
} from 'lucide-vue-next'
import DashboardTab from './components/DashboardTab.vue'
import ScanTab from './components/ScanTab.vue'
import SimilarTab from './components/SimilarTab.vue'
import RulesTab from './components/RulesTab.vue'
import PlansTab from './components/PlansTab.vue'
import QuarantineTab from './components/QuarantineTab.vue'
import WatchTab from './components/WatchTab.vue'
import SettingsTab from './components/SettingsTab.vue'

type TabKey =
  | 'dashboard'
  | 'scan'
  | 'similar'
  | 'rules'
  | 'plans'
  | 'quarantine'
  | 'watch'
  | 'settings'

interface NavItem {
  key: TabKey
  label: string
  subtitle: string
  icon: Component
}

interface NavGroup {
  label: string
  items: NavItem[]
}

const navGroups: NavGroup[] = [
  {
    label: '总览',
    items: [
      { key: 'dashboard', label: '仪表盘', subtitle: '索引资产、重复冗余与事务执行全景', icon: LayoutDashboard }
    ]
  },
  {
    label: '检测与清理',
    items: [
      { key: 'scan', label: '扫描查重', subtitle: '头中尾抽样分桶 + 全量 SHA-256 精确查重', icon: ScanSearch },
      { key: 'similar', label: '相似图片', subtitle: '64-bit dHash 感知哈希与并查集相似图聚类', icon: Images }
    ]
  },
  {
    label: '自动化与事务',
    items: [
      { key: 'rules', label: '规则管理', subtitle: '按优先级声明式匹配条件并渲染路径模板', icon: SlidersHorizontal },
      { key: 'plans', label: '执行中心', subtitle: 'WAL 预检日志事务执行与逆序一键回滚', icon: GitCommitHorizontal },
      { key: 'watch', label: '目录监控', subtitle: 'WatchService 实时监听新文件稳定后自动归档', icon: Radar }
    ]
  },
  {
    label: '系统保障',
    items: [
      { key: 'quarantine', label: '安全区', subtitle: '30 天隔离保护缓冲，随时恢复或物理清除', icon: ShieldCheck },
      { key: 'settings', label: '设置', subtitle: '扫描排除项与运行参数覆盖管理', icon: Settings }
    ]
  }
]

const navByKey = Object.fromEntries(
  navGroups.flatMap(g => g.items.map(item => [item.key, item]))
) as Record<TabKey, NavItem>

const activeTab = ref<TabKey>('dashboard')
const mountedTabs = reactive(new Set<TabKey>(['dashboard']))
const mobileOpen = ref(false)
const refreshing = ref(false)
const isDark = ref(true)

const currentMeta = computed(() => navByKey[activeTab.value])

const tabRefs: Partial<Record<TabKey, ComponentPublicInstance | null>> = {}
const setRef = (name: TabKey) => (el: Element | ComponentPublicInstance | null) => {
  tabRefs[name] = el as ComponentPublicInstance | null
}

function switchTab(name: TabKey) {
  const alreadyMounted = mountedTabs.has(name)
  mountedTabs.add(name)
  activeTab.value = name
  mobileOpen.value = false
  if (alreadyMounted) {
    ;(tabRefs[name] as { refresh?: () => void } | null | undefined)?.refresh?.()
  }
}

async function triggerRefresh() {
  const inst = tabRefs[activeTab.value] as { refresh?: () => void | Promise<void> } | null | undefined
  if (!inst?.refresh) return
  refreshing.value = true
  try {
    await inst.refresh()
  } finally {
    window.setTimeout(() => {
      refreshing.value = false
    }, 260)
  }
}

function applyTheme(dark: boolean, persist = true) {
  isDark.value = dark
  const root = document.documentElement
  root.classList.toggle('dark', dark)
  root.style.colorScheme = dark ? 'dark' : 'light'
  root.style.backgroundColor = ''
  const meta = document.querySelector('meta[name="color-scheme"]')
  if (meta) meta.setAttribute('content', dark ? 'dark' : 'light')
  if (persist) {
    try {
      localStorage.setItem('ark-theme', dark ? 'dark' : 'light')
    } catch {
      // ignore storage errors
    }
  }
}

function toggleTheme() {
  applyTheme(!isDark.value)
}

function onStorage(e: StorageEvent) {
  if (e.key === 'ark-theme') {
    applyTheme(e.newValue !== 'light', false)
  }
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && mobileOpen.value) {
    mobileOpen.value = false
  }
}

onMounted(() => {
  isDark.value = document.documentElement.classList.contains('dark')
  window.addEventListener('storage', onStorage)
  window.addEventListener('keydown', onKeydown)
})

onUnmounted(() => {
  window.removeEventListener('storage', onStorage)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div class="ark-shell">
    <div v-if="mobileOpen" class="ark-backdrop" @click="mobileOpen = false" />

    <aside class="ark-sidebar" :class="{ 'is-open': mobileOpen }" aria-label="主导航">
      <div class="sidebar-brand">
        <div class="brand-lockup">
          <svg class="brand-mark" viewBox="0 0 36 36" aria-hidden="true">
            <defs>
              <linearGradient id="ark-logo-grad" x1="0" y1="0" x2="1" y2="1">
                <stop offset="0" stop-color="#748ffc" />
                <stop offset="1" stop-color="#4c6ef5" />
              </linearGradient>
            </defs>
            <rect x="1" y="1" width="34" height="34" rx="10" fill="url(#ark-logo-grad)" />
            <path
              d="M9 14.5 18 10l9 4.5v7L18 26l-9-4.5z"
              fill="none"
              stroke="rgba(255,255,255,.96)"
              stroke-width="2"
              stroke-linejoin="round"
            />
            <path
              d="M9 14.5 18 19l9-4.5M18 19v7"
              fill="none"
              stroke="rgba(255,255,255,.6)"
              stroke-width="2"
              stroke-linejoin="round"
            />
          </svg>
          <div class="brand-copy">
            <span class="brand-name">FileArk</span>
            <span class="brand-sub">文件方舟 · v1.2</span>
          </div>
        </div>
        <button
          type="button"
          class="icon-btn mobile-close"
          aria-label="关闭侧边栏"
          @click="mobileOpen = false"
        >
          <X :size="16" :stroke-width="1.75" aria-hidden="true" />
        </button>
      </div>

      <nav class="sidebar-nav">
        <div v-for="group in navGroups" :key="group.label" class="nav-group">
          <div class="nav-group-label">{{ group.label }}</div>
          <button
            v-for="item in group.items"
            :key="item.key"
            type="button"
            class="nav-item"
            :class="{ 'is-active': activeTab === item.key }"
            :aria-current="activeTab === item.key ? 'page' : undefined"
            @click="switchTab(item.key)"
          >
            <component :is="item.icon" :size="17" :stroke-width="1.75" class="nav-icon" aria-hidden="true" />
            <span class="nav-label">{{ item.label }}</span>
          </button>
        </div>
      </nav>

      <div class="sidebar-foot">
        <button type="button" class="shield-capsule" @click="switchTab('quarantine')">
          <ShieldCheck :size="15" :stroke-width="1.9" class="shield-icon" aria-hidden="true" />
          <div class="shield-copy">
            <strong>安全区 30 天隔离保护已启用</strong>
            <span>所有删除先进安全区，操作可逆</span>
          </div>
        </button>
      </div>
    </aside>

    <div class="ark-main">
      <header class="ark-topbar">
        <div class="topbar-left">
          <button
            type="button"
            class="icon-btn mobile-menu"
            aria-label="打开导航菜单"
            @click="mobileOpen = true"
          >
            <Menu :size="18" :stroke-width="1.75" aria-hidden="true" />
          </button>
          <div class="topbar-titles">
            <h1>{{ currentMeta.label }}</h1>
            <p>{{ currentMeta.subtitle }}</p>
          </div>
        </div>

        <div class="topbar-actions">
          <button
            type="button"
            class="topbar-btn"
            :disabled="refreshing"
            aria-label="刷新当前视图"
            @click="triggerRefresh"
          >
            <RefreshCw :size="15" :stroke-width="1.75" :class="{ 'is-spin': refreshing }" aria-hidden="true" />
            <span class="btn-label">刷新</span>
          </button>
          <button
            type="button"
            class="topbar-btn"
            :aria-label="isDark ? '切换至亮色主题' : '切换至暗色主题'"
            :title="isDark ? '切换至亮色模式' : '切换至暗色模式'"
            @click="toggleTheme"
          >
            <Sun v-if="isDark" :size="15" :stroke-width="1.75" aria-hidden="true" />
            <Moon v-else :size="15" :stroke-width="1.75" aria-hidden="true" />
            <span class="btn-label">{{ isDark ? '亮色' : '暗色' }}</span>
          </button>
        </div>
      </header>

      <main class="ark-content">
        <div class="ark-stage">
          <DashboardTab
            v-if="mountedTabs.has('dashboard')"
            v-show="activeTab === 'dashboard'"
            :ref="setRef('dashboard')"
            @navigate="switchTab"
          />
          <ScanTab
            v-if="mountedTabs.has('scan')"
            v-show="activeTab === 'scan'"
            :ref="setRef('scan')"
            @navigate="switchTab"
          />
          <SimilarTab
            v-if="mountedTabs.has('similar')"
            v-show="activeTab === 'similar'"
            :ref="setRef('similar')"
          />
          <RulesTab
            v-if="mountedTabs.has('rules')"
            v-show="activeTab === 'rules'"
            :ref="setRef('rules')"
          />
          <PlansTab
            v-if="mountedTabs.has('plans')"
            v-show="activeTab === 'plans'"
            :ref="setRef('plans')"
          />
          <QuarantineTab
            v-if="mountedTabs.has('quarantine')"
            v-show="activeTab === 'quarantine'"
            :ref="setRef('quarantine')"
          />
          <WatchTab
            v-if="mountedTabs.has('watch')"
            v-show="activeTab === 'watch'"
            :ref="setRef('watch')"
            @navigate="switchTab"
          />
          <SettingsTab
            v-if="mountedTabs.has('settings')"
            v-show="activeTab === 'settings'"
            :ref="setRef('settings')"
          />
        </div>
      </main>
    </div>
  </div>
</template>

<style scoped>
.ark-shell {
  display: flex;
  min-height: 100vh;
  background: var(--ark-bg);
  color: var(--ark-ink);
}

.ark-sidebar {
  position: fixed;
  inset: 0 auto 0 0;
  width: 228px;
  display: flex;
  flex-direction: column;
  background: var(--ark-sidebar);
  border-right: 1px solid var(--ark-border);
  z-index: 40;
  transition: transform 0.25s var(--ark-ease);
}

.sidebar-brand {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px 12px;
  border-bottom: 1px solid var(--ark-border);
}

.brand-lockup {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.brand-mark {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 9px;
  box-shadow: 0 4px 14px rgba(91, 124, 250, 0.34);
}

.brand-copy {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.brand-name {
  font-size: 15px;
  font-weight: 750;
  letter-spacing: -0.02em;
  color: var(--ark-ink);
  line-height: 1.2;
}

.brand-sub {
  font-size: 11px;
  color: var(--ark-text-3);
  line-height: 1.3;
  margin-top: 1px;
}

.sidebar-nav {
  flex: 1;
  overflow-y: auto;
  padding: 12px 10px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.nav-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nav-group-label {
  padding: 0 10px 4px;
  font-size: 11px;
  font-weight: 650;
  letter-spacing: 0.05em;
  color: var(--ark-text-3);
}

.nav-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--ark-text-2);
  font-family: inherit;
  font-size: 13.5px;
  font-weight: 550;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.16s var(--ark-ease), color 0.16s var(--ark-ease), border-color 0.16s var(--ark-ease);
}

.nav-item:hover {
  background: var(--ark-surface-hover);
  color: var(--ark-ink);
}

.nav-item.is-active {
  background: var(--ark-primary-tint);
  border-color: var(--ark-primary-border);
  color: var(--ark-ink);
  font-weight: 650;
}

.nav-item.is-active .nav-icon {
  color: var(--ark-primary-bright);
}

.nav-icon {
  flex-shrink: 0;
  color: var(--ark-text-3);
  transition: color 0.16s var(--ark-ease);
}

.nav-item:hover .nav-icon {
  color: var(--ark-ink);
}

.nav-label {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sidebar-foot {
  padding: 10px;
  border-top: 1px solid var(--ark-border);
}

.shield-capsule {
  width: 100%;
  display: flex;
  align-items: flex-start;
  gap: 9px;
  padding: 9px 10px;
  border-radius: 9px;
  background: var(--ark-green-tint);
  border: 1px solid var(--ark-green-border);
  color: var(--ark-ink);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: filter 0.16s var(--ark-ease);
}

.shield-capsule:hover {
  filter: brightness(1.06);
}

.shield-icon {
  color: var(--ark-green);
  flex-shrink: 0;
  margin-top: 1px;
}

.shield-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.shield-copy strong {
  font-size: 11.5px;
  font-weight: 650;
  color: var(--ark-green);
  line-height: 1.3;
}

.shield-copy span {
  font-size: 11px;
  color: var(--ark-text-2);
  line-height: 1.3;
}

.ark-main {
  flex: 1;
  min-width: 0;
  margin-left: 228px;
  display: flex;
  flex-direction: column;
}

.ark-topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  height: 52px;
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  background: var(--ark-glass);
  backdrop-filter: blur(16px) saturate(1.4);
  -webkit-backdrop-filter: blur(16px) saturate(1.4);
  border-bottom: 1px solid var(--ark-border);
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.topbar-titles {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}

.topbar-titles h1 {
  margin: 0;
  font-size: 15.5px;
  font-weight: 700;
  letter-spacing: -0.015em;
  color: var(--ark-ink);
  white-space: nowrap;
}

.topbar-titles p {
  margin: 0;
  font-size: 12px;
  color: var(--ark-text-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.topbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.topbar-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 11px;
  border-radius: 8px;
  border: 1px solid var(--ark-border-strong);
  background: var(--ark-surface);
  color: var(--ark-text-2);
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s var(--ark-ease), color 0.16s var(--ark-ease), border-color 0.16s var(--ark-ease);
}

.topbar-btn:hover {
  background: var(--ark-surface-hover);
  border-color: var(--ark-primary-border);
  color: var(--ark-ink);
}

.topbar-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

.is-spin {
  animation: ark-spin 0.65s linear infinite;
}

@keyframes ark-spin {
  to {
    transform: rotate(360deg);
  }
}

.icon-btn {
  display: none;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 8px;
  border: 1px solid var(--ark-border-strong);
  background: var(--ark-surface);
  color: var(--ark-ink);
  cursor: pointer;
}

.ark-content {
  flex: 1;
  padding: 20px 24px 32px;
}

.ark-stage {
  max-width: 1220px;
  margin: 0 auto;
}

.ark-backdrop {
  display: none;
}

@media (max-width: 860px) {
  .ark-sidebar {
    transform: translateX(-100%);
    width: 248px;
    box-shadow: var(--ark-shadow-md);
  }

  .ark-sidebar.is-open {
    transform: translateX(0);
  }

  .ark-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(5, 7, 11, 0.56);
    backdrop-filter: blur(2px);
    z-index: 35;
  }

  .ark-main {
    margin-left: 0;
  }

  .mobile-menu,
  .mobile-close {
    display: inline-flex;
  }

  .ark-topbar {
    padding: 0 14px;
  }

  .topbar-titles p {
    display: none;
  }

  .btn-label {
    display: none;
  }

  .topbar-btn {
    padding: 0 9px;
  }

  .ark-content {
    padding: 14px 14px 28px;
  }
}
</style>
