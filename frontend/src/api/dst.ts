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
  progressMessage?: string | null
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

export function getPlayerList(instanceId: number, type: 'admin' | 'block' | 'whitelist') {
  return get<string[]>('/players/list', { instanceId, type })
}

export function savePlayerList(instanceId: number, type: 'admin' | 'block' | 'whitelist', userIds: string[]) {
  return post<void>('/players/list', { instanceId, type, userIds })
}

export function addPlayerEntry(instanceId: number, type: 'admin' | 'block' | 'whitelist', userId: string) {
  return post<void>('/players/entry', { instanceId, type, userId })
}

export function removePlayerEntry(instanceId: number, type: 'admin' | 'block' | 'whitelist', userId: string) {
  return request<void>('/players/entry?instanceId=' + instanceId + '&type=' + type + '&userId=' + encodeURIComponent(userId), { method: 'DELETE' })
}

// ========== 玩家域查询（ADR-0006） ==========

export interface GanttEntry {
  uid: string
  nickname: string
  prefab: string
  startTime: number
  endTime: number
  durationMs: number
}

export function getPlayerGantt(instanceId: number, fromTs = 0) {
  return get<GanttEntry[]>('/players/gantt', { instanceId, fromTs })
}

export interface StatPoint {
  ts: number
  onlineCount: number
}

export interface OnlineTimeEntry {
  uid: string
  nickname: string
  onlineMs: number
}

export function getPlayerStatistics(instanceId: number, fromTs = 0, granularityMinutes = 30) {
  return get<{ countSeries: StatPoint[]; onlineTime: OnlineTimeEntry[] }>('/players/statistics',
    { instanceId, fromTs, granularityMinutes })
}

export interface ChatMessage {
  time: string
  type: string
  uid: string | null
  nickname: string
  message: string
  absoluteTime: string | null
}

export function getPlayerChat(instanceId: number, lines = 100, needTime = true) {
  return get<ChatMessage[]>('/players/chat', { instanceId, lines, needTime })
}

export interface UidMapEntry {
  uid: string
  instanceId: number
  nickname: string
  lastSeen: number
}

export function searchUidMap(instanceId: number | undefined, q: string, page = 1, size = 20) {
  return get<UidMapEntry[]>('/players/uidmap', { instanceId, q, page, size })
}

export interface SamplingConfig {
  intervalMinutes: number
  retentionDays: number
}

export function getSamplingConfig() {
  return get<SamplingConfig>('/players/sampling-config')
}

export function saveSamplingConfig(body: SamplingConfig) {
  return put<SamplingConfig>('/players/sampling-config', body)
}

/** 控制台在线玩家查询用（带锚点的格式化输出，前端可解析成表格） */
export const ONLINE_PLAYERS_LUA =
  'for i, v in ipairs(TheNet:GetClientTable()) do ' +
  'print(string.format("playerlist %s [%d] %s <-@dmp@-> %s <-@dmp@-> %s", ' +
  '99999999, i-1, v.userid, v.name, v.prefab)) end'

// ========== Mod 管理 ==========

export interface ModEntry {
  /** modoverrides.lua 原始键（workshop-<id> 或特殊键 client_mods_disabled） */
  key: string
  enabled: boolean
  configurationOptions: Record<string, any> | null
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

export interface WorkshopItem {
  id: string
  title: string | null
  previewUrl: string | null
  fileSize: number | null
  subscriptions: number | null
  description: string | null
}

/** 文本搜索工坊（需实例配置 dst.steamApiKey） */
export function searchWorkshop(instanceId: number, text: string, page = 1, pageSize = 20) {
  return get<{ total: number; rows: WorkshopItem[] }>('/mods/search', { instanceId, text, page, pageSize })
}

/** 提交工坊 mod 下载任务，返回 taskId */
export function submitModDownload(instanceId: number, modId: string) {
  return post<string>('/mods/download', { instanceId, modId })
}

export function getModDownloadTask(taskId: string) {
  return get<TaskVO>(`/mods/download/${taskId}`)
}

export interface ConfigurationOption {
  name: string
  label: string
  hover: string
  options: { description: string; data: any; hover: string }[] | null
  defaultValue: any
}

export function getModConfigStructure(instanceId: number, shard: 'master' | 'caves', modId: string) {
  return get<ConfigurationOption[]>('/mods/config-structure', { instanceId, shard, modId })
}

export function saveModConfigValue(
  instanceId: number,
  shard: 'master' | 'caves',
  modId: string,
  values: Record<string, any>
) {
  return put<void>('/mods/config-value', { instanceId, shard, modId, values })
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

export function getBackupTask(taskId: string) {
  return get<TaskVO>(`/backup/task/${taskId}`)
}

// ========== 回档快照（DST 原生 session 回档点） ==========

export interface SnapshotFile {
  shard: string
  name: string
  size: number
  lastModified: number
}

export function listSnapshots(instanceId: number) {
  return get<SnapshotFile[]>('/backup/snapshots', { instanceId })
}

export function deleteSnapshot(instanceId: number, name: string) {
  return request<number>(`/backup/snapshots?instanceId=${instanceId}&name=${encodeURIComponent(name)}`, { method: 'DELETE' })
}

// ========== 定时任务统一管理（ADR-0008） ==========

export interface SchedulePlan {
  planId: string
  name: string
  cron: string
  enabled: boolean | null
  nextFireTime: string | null
  lastRunStatus: string | null
  lastRunTime: string | null
}

export interface ScheduleTypeConfig {
  config: Record<string, any>
  plans: SchedulePlan[]
}

export interface SchedulesAggregate {
  types: Record<string, ScheduleTypeConfig>
}

export function getSchedules(instanceId: number) {
  return get<SchedulesAggregate>(`/schedules/${instanceId}`)
}

export function saveScheduleType(instanceId: number, type: string, body: Record<string, any>) {
  return put<void>(`/schedules/${instanceId}/${type}`, body)
}

export function triggerScheduleType(instanceId: number, type: string) {
  return post<string[]>(`/schedules/${instanceId}/${type}/trigger`)
}

export function getScheduleRuns(planId: string, page = 1, size = 10) {
  return get<{ records: ScheduleRunVO[]; total: number }>(`/schedules/runs/${planId}`, { page, size })
}

export interface ScheduleRunVO {
  id: string
  scheduleId: string
  status: string
  startTime: string | null
  endTime: string | null
  errorMessage: string | null
}

export function getScheduleRunLogs(runId: string) {
  return get<{ message: string; level: string; createTime: string }[]>(`/schedules/runlogs/${runId}`)
}

// ========== 智能更新 ==========

export interface SmartUpdateConfig {
  enabled: boolean
  hour: number
  minute: number
  lastCheckTime: string | null
  lastLocalVersion: number | null
  lastServerVersion: number | null
  lastCheckResult: string | null
  localVersion: number | null
  plans?: SchedulePlan[]
}

export function saveSmartUpdate(instanceId: number, body: { enabled: boolean; hour: number; minute: number }) {
  return put<void>(`/smart-update/${instanceId}`, body)
}

export function checkSmartUpdate(instanceId: number) {
  return post<{ updateAvailable: boolean; localVersion: number | null; serverVersion: number | null; message: string }>(
    `/smart-update/${instanceId}/check`)
}

// ========== 游戏更新 ==========

export function submitGameUpdate(instanceId: number) {
  return post<string>('/console/update', { instanceId })
}
