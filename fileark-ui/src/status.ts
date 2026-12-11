import type { Operation, Plan, ScanRow } from './types'

export type PillTone = 'primary' | 'green' | 'amber' | 'red' | 'muted' | 'violet'

export interface StatusMeta {
  label: string
  tone: PillTone
  pulse?: boolean
}

export const PLAN_STATUS_META: Record<Plan['status'], StatusMeta> = {
  PLANNED: { label: '待执行', tone: 'primary' },
  EXECUTING: { label: '执行中', tone: 'primary', pulse: true },
  EXECUTED: { label: '已执行', tone: 'green' },
  FAILED: { label: '执行失败', tone: 'red' },
  ROLLED_BACK: { label: '已回滚', tone: 'amber' },
  NEEDS_REVIEW: { label: '待人工复核', tone: 'amber', pulse: true },
  ACKNOWLEDGED: { label: '已复核闭环', tone: 'muted' }
}

export const SCAN_STATUS_META: Record<ScanRow['status'], StatusMeta> = {
  RUNNING: { label: '扫描中', tone: 'primary', pulse: true },
  DONE: { label: '已完成', tone: 'green' },
  CANCELLED: { label: '已取消', tone: 'muted' },
  FAILED: { label: '扫描失败', tone: 'red' }
}

export const OP_STATUS_META: Record<Operation['status'], StatusMeta> = {
  PENDING: { label: '待执行', tone: 'primary' },
  DONE: { label: '已完成', tone: 'green' },
  FAILED: { label: '失败', tone: 'red' },
  SKIPPED: { label: '已跳过', tone: 'amber' }
}

export const OP_TYPE_LABELS: Record<Operation['type'], string> = {
  MOVE: '移动文件',
  RENAME: '重命名',
  DELETE_TO_QUARANTINE: '移入安全区'
}

export const CATEGORY_COLORS: Record<string, string> = {
  IMAGE: 'var(--ark-cat-image)',
  VIDEO: 'var(--ark-cat-video)',
  AUDIO: 'var(--ark-cat-audio)',
  DOCUMENT: 'var(--ark-cat-document)',
  ARCHIVE: 'var(--ark-cat-archive)',
  CODE: 'var(--ark-cat-code)',
  OTHER: 'var(--ark-cat-other)'
}

export function planStatusMeta(status: string): StatusMeta {
  return (PLAN_STATUS_META as Record<string, StatusMeta>)[status] ?? { label: status, tone: 'muted' }
}

export function scanStatusMeta(status: string): StatusMeta {
  return (SCAN_STATUS_META as Record<string, StatusMeta>)[status] ?? { label: status, tone: 'muted' }
}

export function opStatusMeta(status: string): StatusMeta {
  return (OP_STATUS_META as Record<string, StatusMeta>)[status] ?? { label: status, tone: 'muted' }
}

export function opTypeLabel(type: string): string {
  return (OP_TYPE_LABELS as Record<string, string>)[type] ?? type
}

export function splitPath(fullPath: string): { dir: string; name: string } {
  if (!fullPath) return { dir: '', name: '' }
  const idx = Math.max(fullPath.lastIndexOf('/'), fullPath.lastIndexOf('\\'))
  if (idx < 0) return { dir: '', name: fullPath }
  return {
    dir: fullPath.slice(0, idx + 1),
    name: fullPath.slice(idx + 1)
  }
}

export function parseJsonSafe<T>(raw: string | null | undefined): T | null {
  if (!raw) return null
  try {
    return JSON.parse(raw) as T
  } catch {
    return null
  }
}
