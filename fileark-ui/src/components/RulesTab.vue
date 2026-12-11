<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, CheckCircle2, Pencil, Play, Plus, SlidersHorizontal, Trash2 } from 'lucide-vue-next'
import { api, errText } from '../api'
import { CATEGORY_LABELS } from '../utils'
import { opStatusMeta, opTypeLabel, planStatusMeta } from '../status'
import type { Condition, Plan, Rule } from '../types'

const rules = ref<Rule[]>([])
const loading = ref(true)
const visible = ref(false)
const editing = ref<Rule | null>(null)
const saving = ref(false)
const applyVisible = ref(false)
const applyRule = ref<Rule | null>(null)
const targetDir = ref('')
const applying = ref(false)
const applyPreview = ref<Plan | null>(null)

const emptyRule = (): Rule => ({
  id: 0,
  name: '',
  priority: 5,
  enabled: true,
  conditions: [{ field: 'TYPE', op: 'EQ', value: 'IMAGE' }],
  action: { type: 'MOVE', targetTemplate: '{type}/{yyyy}/{MM}', tag: null }
})

const fields: Condition['field'][] = ['TYPE', 'SIZE_BYTES', 'AGE_DAYS', 'NAME_REGEX_FIELD', 'SRC_PREFIX']
const ops: Condition['op'][] = ['EQ', 'NEQ', 'GT', 'GTE', 'LT', 'LTE', 'MATCHES']

const FIELD_LABELS: Record<Condition['field'], string> = {
  TYPE: '类型',
  SIZE_BYTES: '大小（字节）',
  AGE_DAYS: '文件龄（天）',
  NAME_REGEX_FIELD: '文件名正则',
  SRC_PREFIX: '路径前缀'
}

const OP_LABELS: Record<Condition['op'], string> = {
  EQ: '等于',
  NEQ: '不等于',
  GT: '大于',
  GTE: '大于等于',
  LT: '小于',
  LTE: '小于等于',
  MATCHES: '正则匹配'
}

const ACTION_LABELS: Record<Rule['action']['type'], string> = {
  MOVE: '移动归档',
  RENAME: '重命名',
  TAG: '添加标签'
}

const categories = Object.keys(CATEGORY_LABELS)

const VALUE_PLACEHOLDERS: Record<Condition['field'], string> = {
  TYPE: '从下拉选择类别',
  SIZE_BYTES: '字节数，如 102400',
  AGE_DAYS: '天数，如 30',
  NAME_REGEX_FIELD: '文件名正则，如 report.*\\.pdf',
  SRC_PREFIX: '路径前缀，如 D:/照片'
}

function condValueLabel(c: Condition): string {
  return c.field === 'TYPE' ? (CATEGORY_LABELS[c.value] ?? c.value) : c.value
}

async function refresh() {
  loading.value = true
  try {
    rules.value = (await api.rules()).data
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = emptyRule()
  visible.value = true
}

function openEdit(rule: Rule) {
  editing.value = JSON.parse(JSON.stringify(rule))
  visible.value = true
}

async function toggleEnabled(rule: Rule, val: boolean) {
  const prev = rule.enabled
  rule.enabled = val
  try {
    await api.updateRule({ ...rule, enabled: val })
    ElMessage.success(val ? `已启用规则「${rule.name}」` : `已停用规则「${rule.name}」`)
  } catch (e) {
    rule.enabled = prev
    ElMessage.error(errText(e))
  }
}

async function save() {
  if (!editing.value) return
  saving.value = true
  try {
    if (editing.value.id) {
      await api.updateRule(editing.value)
    } else {
      await api.createRule(editing.value)
    }
    visible.value = false
    ElMessage.success('规则已保存')
    await refresh()
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    saving.value = false
  }
}

async function remove(rule: Rule) {
  try {
    await ElMessageBox.confirm(`删除规则「${rule.name}」？`, '删除规则', { type: 'warning' })
  } catch {
    return
  }
  try {
    await api.deleteRule(rule.id)
    ElMessage.success('规则已删除')
  } catch (e) {
    ElMessage.error(errText(e))
  }
  await refresh()
}

function openApply(rule: Rule) {
  applyRule.value = rule
  targetDir.value = ''
  applyPreview.value = null
  applyVisible.value = true
}

async function previewApply() {
  if (!applyRule.value || !targetDir.value.trim()) {
    ElMessage.warning('请填写目标目录')
    return
  }
  applying.value = true
  try {
    applyPreview.value = (
      await api.dryRun({
        kind: 'RULE_APPLY',
        refId: applyRule.value.id,
        targetDir: targetDir.value.trim()
      })
    ).data
  } catch (e) {
    applyPreview.value = null
    ElMessage.error(errText(e))
  } finally {
    applying.value = false
  }
}

async function applyCreate(andExecute: boolean) {
  if (!applyRule.value || !targetDir.value.trim()) return
  applying.value = true
  try {
    const { data: plan } = await api.createPlan({
      kind: 'RULE_APPLY',
      refId: applyRule.value.id,
      targetDir: targetDir.value.trim()
    })
    if (andExecute) {
      const { data: executed } = await api.execute(plan.id)
      ElMessage.success(`规则已应用（计划 #${executed.id}：${planStatusMeta(executed.status).label}）`)
    } else {
      ElMessage.success(`计划 #${plan.id} 已创建，请到「执行中心」执行`)
    }
    applyVisible.value = false
  } catch (e) {
    ElMessage.error(errText(e))
  } finally {
    applying.value = false
  }
}

refresh()

defineExpose({ refresh })
</script>

<template>
  <div class="ark-section-gap">
    <section class="ark-card toolbar-card">
      <div class="toolbar-meta">
        <SlidersHorizontal :size="16" :stroke-width="1.8" aria-hidden="true" />
        <span>按优先级数字从小到大顺序求值，首条命中即生效。</span>
        <span class="ark-pill tone-muted ark-mono">{{ rules.length }} 条规则</span>
      </div>
      <el-button type="primary" @click="openCreate">
        <Plus :size="15" :stroke-width="2" style="margin-right: 5px" aria-hidden="true" />
        新建规则
      </el-button>
    </section>

    <div v-if="loading && rules.length === 0" class="ark-section-gap">
      <div v-for="i in 3" :key="i" class="ark-skeleton" style="height: 102px" />
    </div>

    <section v-else-if="rules.length === 0" class="ark-empty">
      <svg class="ark-empty-art" viewBox="0 0 64 64" fill="none" aria-hidden="true">
        <path d="M14 20h36M14 32h36M14 44h36" stroke="currentColor" stroke-width="1.7" stroke-opacity="0.4" stroke-linecap="round" />
        <circle cx="24" cy="20" r="4" fill="currentColor" />
        <circle cx="40" cy="32" r="4" fill="currentColor" />
        <circle cx="28" cy="44" r="4" fill="currentColor" />
      </svg>
      <h3 class="ark-empty-title">尚未配置整理规则</h3>
      <p class="ark-empty-desc">
        创建一条规则（例如按图片/文档类型与年份自动归档），可用于手动试运行或目录监控自动整理。
      </p>
      <el-button type="primary" @click="openCreate">创建第一条规则</el-button>
    </section>

    <section v-else class="rule-list">
      <article v-for="rule in rules" :key="rule.id" class="ark-card rule-card" :class="{ 'is-disabled': !rule.enabled }">
        <div class="rule-head">
          <div class="rule-title-row">
            <span class="prio-badge ark-mono">P{{ rule.priority }}</span>
            <h3 class="rule-name">{{ rule.name }}</h3>
            <span class="ark-pill" :class="rule.enabled ? 'tone-green' : 'tone-muted'">
              <span class="ark-pill-dot" />
              {{ rule.enabled ? '已启用' : '已停用' }}
            </span>
          </div>
          <div class="rule-actions">
            <el-switch
              :model-value="rule.enabled"
              size="small"
              aria-label="切换规则启用状态"
              @change="(v: string | number | boolean) => toggleEnabled(rule, Boolean(v))"
            />
            <el-button size="small" type="primary" plain @click="openApply(rule)">
              <Play :size="12" :stroke-width="2" style="margin-right: 4px" aria-hidden="true" />
              试运行
            </el-button>
            <el-button size="small" @click="openEdit(rule)">
              <Pencil :size="12" :stroke-width="1.9" style="margin-right: 4px" aria-hidden="true" />
              编辑
            </el-button>
            <el-button size="small" type="danger" text @click="remove(rule)">
              <Trash2 :size="13" :stroke-width="1.8" aria-hidden="true" />
            </el-button>
          </div>
        </div>

        <div class="logic-chain">
          <span class="logic-kw ark-mono">IF</span>
          <template v-for="(c, idx) in rule.conditions" :key="idx">
            <span v-if="idx > 0" class="logic-and">且</span>
            <span class="cond-pill">
              <span class="cond-field">{{ FIELD_LABELS[c.field] }}</span>
              <span class="cond-op">{{ OP_LABELS[c.op] }}</span>
              <strong class="cond-val ark-mono">{{ condValueLabel(c) }}</strong>
            </span>
          </template>

          <span class="logic-arrow" aria-hidden="true">
            <ArrowRight :size="14" :stroke-width="2" />
          </span>

          <span class="logic-kw tone-then ark-mono">THEN</span>
          <span class="action-pill">
            <span class="action-kind">{{ ACTION_LABELS[rule.action.type] }}</span>
            <code class="action-tpl ark-mono">{{ rule.action.targetTemplate ?? rule.action.tag }}</code>
          </span>
        </div>
      </article>
    </section>

    <!-- 新建/编辑规则弹窗 -->
    <el-dialog v-model="visible" :title="editing?.id ? '编辑规则' : '新建规则'" width="min(640px, 92vw)">
      <el-form v-if="editing" label-width="84px">
        <el-form-item label="规则名称">
          <el-input v-model="editing.name" placeholder="例如：照片按年月归档" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="editing.priority" :min="1" :max="99" />
          <span class="form-hint">数字越小越优先匹配</span>
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="editing.enabled" />
        </el-form-item>
        <el-form-item v-for="(c, i) in editing.conditions" :key="i" :label="`条件 ${i + 1}`">
          <div class="cond-editor-row">
            <el-select v-model="c.field" style="width: 148px">
              <el-option v-for="f in fields" :key="f" :value="f" :label="FIELD_LABELS[f]" />
            </el-select>
            <el-select v-model="c.op" style="width: 108px">
              <el-option v-for="o in ops" :key="o" :value="o" :label="OP_LABELS[o]" />
            </el-select>
            <el-select v-if="c.field === 'TYPE'" v-model="c.value" style="flex: 1; min-width: 120px">
              <el-option v-for="cat in categories" :key="cat" :value="cat" :label="CATEGORY_LABELS[cat]" />
            </el-select>
            <el-input v-else v-model="c.value" style="flex: 1; min-width: 120px" :placeholder="VALUE_PLACEHOLDERS[c.field]" />
            <el-button
              text
              type="danger"
              :disabled="editing.conditions.length <= 1"
              @click="editing.conditions.splice(i, 1)"
            >
              删
            </el-button>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button size="small" @click="editing.conditions.push({ field: 'AGE_DAYS', op: 'GTE', value: '30' })">
            + 添加条件
          </el-button>
        </el-form-item>
        <el-form-item label="执行动作">
          <div class="cond-editor-row">
            <el-select v-model="editing.action.type" style="width: 124px">
              <el-option v-for="(label, type) in ACTION_LABELS" :key="type" :value="type" :label="label" />
            </el-select>
            <el-input
              v-if="editing.action.type !== 'TAG'"
              v-model="editing.action.targetTemplate"
              placeholder="{type}/{yyyy}/{MM} 或 {name}_已整理{ext}"
              style="flex: 1"
            />
            <el-input v-else v-model="editing.action.tag" placeholder="标签名称" style="flex: 1" />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存规则</el-button>
      </template>
    </el-dialog>

    <!-- 规则试运行弹窗 -->
    <el-dialog v-model="applyVisible" :title="`试运行规则「${applyRule?.name ?? ''}」`" width="min(760px, 92vw)">
      <el-form label-width="84px" @submit.prevent>
        <el-form-item label="目标目录">
          <el-input
            v-model="targetDir"
            placeholder="对最近扫描索引中该目录下的文件生效，如 D:/照片"
            @keyup.enter="previewApply"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">
        「试运行预览」仅做预检不修改磁盘；创建后的计划可在「执行中心」执行或一键回滚。
      </p>

      <template v-if="applyPreview">
        <div class="ark-callout tone-green" style="margin-bottom: 12px">
          <div class="ark-callout-body">
            <CheckCircle2 :size="16" :stroke-width="2" aria-hidden="true" />
            <span>预检完成：共生成 <strong class="ark-mono">{{ applyPreview.operations.length }}</strong> 条操作</span>
          </div>
        </div>
        <el-table :data="applyPreview.operations" size="small" max-height="300">
          <el-table-column label="操作" width="110">
            <template #default="{ row }">{{ opTypeLabel(row.type) }}</template>
          </el-table-column>
          <el-table-column prop="src" label="源路径" min-width="200" show-overflow-tooltip>
            <template #default="{ row }"><span class="ark-mono">{{ row.src }}</span></template>
          </el-table-column>
          <el-table-column prop="dst" label="目标路径" min-width="200" show-overflow-tooltip>
            <template #default="{ row }"><span class="ark-mono">{{ row.dst ?? '—' }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="104">
            <template #default="{ row }">
              <span class="ark-pill" :class="`tone-${opStatusMeta(row.status).tone}`">
                <span class="ark-pill-dot" />
                {{ opStatusMeta(row.status).label }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="error" label="预检信息" show-overflow-tooltip />
        </el-table>
      </template>

      <template #footer>
        <el-button @click="applyVisible = false">关闭</el-button>
        <el-button :loading="applying" @click="previewApply">试运行预览</el-button>
        <el-button type="primary" :loading="applying" :disabled="!applyPreview" @click="applyCreate(false)">
          创建计划
        </el-button>
        <el-button type="danger" :loading="applying" :disabled="!applyPreview" @click="applyCreate(true)">
          创建并执行
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.toolbar-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--ark-text-2);
}

.rule-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.rule-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.rule-card.is-disabled {
  opacity: 0.72;
}

.rule-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.rule-title-row {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
}

.prio-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 34px;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--ark-primary-bright);
  background: var(--ark-primary-tint);
  border: 1px solid var(--ark-primary-border);
}

.rule-name {
  margin: 0;
  font-size: 14.5px;
  font-weight: 650;
  color: var(--ark-ink);
}

.rule-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.logic-chain {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--ark-surface-2);
  border: 1px solid var(--ark-border);
}

.logic-kw {
  font-size: 11px;
  font-weight: 750;
  letter-spacing: 0.04em;
  padding: 2px 7px;
  border-radius: 5px;
  background: var(--ark-primary-tint);
  color: var(--ark-primary-bright);
}

.logic-kw.tone-then {
  background: var(--ark-green-tint);
  color: var(--ark-green);
}

.logic-and {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ark-text-3);
}

.cond-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 6px;
  background: var(--ark-surface);
  border: 1px solid var(--ark-border-strong);
  font-size: 12px;
}

.cond-field {
  color: var(--ark-text-2);
}

.cond-op {
  color: var(--ark-text-3);
}

.cond-val {
  color: var(--ark-ink);
}

.logic-arrow {
  display: inline-flex;
  color: var(--ark-text-3);
}

.action-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 3px 10px;
  border-radius: 6px;
  background: var(--ark-surface);
  border: 1px solid var(--ark-green-border);
  font-size: 12px;
}

.action-kind {
  color: var(--ark-green);
  font-weight: 600;
}

.action-tpl {
  color: var(--ark-ink);
  font-size: 12px;
}

.cond-editor-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  flex-wrap: wrap;
}

.form-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--ark-text-3);
}

.dialog-hint {
  margin: 0 0 12px;
  font-size: 12.5px;
  color: var(--ark-text-2);
}
</style>
