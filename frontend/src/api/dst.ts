/**
 * DST 插件后端 API 封装。
 *
 * 路径前缀 /api/plugin/dst 由 request.ts 的 API_BASE 提供。
 */
import { get, post, put, request } from './request'

// ========== 控制台 ==========

export function getInstanceStatus(instanceId: number) {
  return post<{ runStatus: number | null; runStatusDesc: string | null }>('/console/status', { instanceId })
}

export function startInstance(instanceId: number) {
  return post<boolean>('/console/start', { instanceId })
}

export function stopInstance(instanceId: number) {
  return post<boolean>('/console/stop', { instanceId })
}

export function restartInstance(instanceId: number) {
  return post<boolean>('/console/restart', { instanceId })
}

export function gracefulShutdown(instanceId: number) {
  return post<void>('/console/shutdown', { instanceId })
}

export function sendCommand(instanceId: number, command: string) {
  return post<void>('/console/command', { instanceId, command })
}

export function broadcast(instanceId: number, message: string) {
  return post<void>('/console/broadcast', { instanceId, message })
}

export function getLogs(instanceId: number, lines = 100) {
  return get<string>('/console/logs', { instanceId, lines })
}

/** 提交控制台查询任务，返回 taskId */
export function submitQuery(instanceId: number, lua: string, shard = 'master') {
  return post<string>('/console/query', { instanceId, lua, shard })
}

export interface TaskVO {
  id: string
  status: string
  result: { output?: string } | null
  resultSummary: string | null
  errorMessage: string | null
  progress: number | null
}

export function getQueryResult(taskId: string) {
  return get<TaskVO>(`/console/query/${taskId}`)
}

// ========== 房间设置 ==========

export type IniSections = Record<string, Record<string, string>>

export function readIni(instanceId: number, file: 'cluster' | 'master' | 'caves') {
  return get<IniSections>('/settings/ini/' + file, { instanceId })
}

export function saveIni(instanceId: number, file: 'cluster' | 'master' | 'caves', sections: IniSections) {
  return post<void>('/settings/ini', { instanceId, file, sections })
}

export function getTokenState(instanceId: number) {
  return post<{ present: boolean; masked: string }>('/settings/token', { instanceId })
}

export function saveToken(instanceId: number, token: string) {
  return put<void>('/settings/token', { instanceId, token })
}

export function readWorldGen(instanceId: number, shard: 'master' | 'caves') {
  return get<string>('/settings/world', { instanceId, shard })
}

export function saveWorldGen(instanceId: number, shard: 'master' | 'caves', lua: string) {
  return post<void>('/settings/world', { instanceId, shard, lua })
}

export function getWorldPresets(shard: 'master' | 'caves') {
  return get<Record<string, string>>('/settings/world/presets', { shard })
}

// ========== 玩家管理 ==========

export function getPlayerList(instanceId: number, type: 'admin' | 'block') {
  return get<string[]>('/players/list', { instanceId, type })
}

export function savePlayerList(instanceId: number, type: 'admin' | 'block', userIds: string[]) {
  return post<void>('/players/list', { instanceId, type, userIds })
}

export function addPlayerEntry(instanceId: number, type: 'admin' | 'block', userId: string) {
  return post<void>('/players/entry', { instanceId, type, userId })
}

export function removePlayerEntry(instanceId: number, type: 'admin' | 'block', userId: string) {
  return request<void>('/players/entry?instanceId=' + instanceId + '&type=' + type + '&userId=' + encodeURIComponent(userId), { method: 'DELETE' })
}

// ========== Mod 管理 ==========

export interface ModEntry {
  workshopId: string
  enabled: boolean
  title: string | null
}

export function listMods(instanceId: number, shard: 'master' | 'caves') {
  return get<ModEntry[]>('/mods', { instanceId, shard })
}

export function saveMods(instanceId: number, shard: 'master' | 'caves', mods: ModEntry[]) {
  return post<void>('/mods', { instanceId, shard, mods })
}

export function queryWorkshop(ids: string) {
  return get<Record<string, string>>('/mods/workshop', { ids })
}

// ========== 备份管理 ==========

export interface BackupFile {
  name: string
  size: number
  lastModified: number
}

export function listBackups(instanceId: number) {
  return get<BackupFile[]>('/backup/list', { instanceId })
}

export function createBackup(instanceId: number, keepCount?: number) {
  return post<string>('/backup/create', { instanceId, keepCount })
}

export function restoreBackup(instanceId: number, backupName: string) {
  return post<string>('/backup/restore', { instanceId, backupName })
}

export function deleteBackup(instanceId: number, backupName: string) {
  return request<void>(`/backup?instanceId=${instanceId}&backupName=${encodeURIComponent(backupName)}`, { method: 'DELETE' })
}

export function backupDownloadUrl(instanceId: number, backupName: string) {
  return `/api/plugin/dst/backup/download?instanceId=${instanceId}&backupName=${encodeURIComponent(backupName)}`
}

export interface ScheduleSpec {
  instanceId?: number
  enabled: boolean
  backupHour: number
  keepCount: number
  lastRunDate?: string | null
}

export function getSchedule(instanceId: number) {
  return get<ScheduleSpec>('/backup/schedule', { instanceId })
}

export function saveSchedule(instanceId: number, spec: ScheduleSpec) {
  return post<ScheduleSpec>('/backup/schedule', { instanceId, spec })
}

export function getBackupTask(taskId: string) {
  return get<TaskVO>(`/backup/task/${taskId}`)
}

// ========== 游戏更新 ==========

export function submitGameUpdate(instanceId: number) {
  return post<string>('/console/update', { instanceId })
}
