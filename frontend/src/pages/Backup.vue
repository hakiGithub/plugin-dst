<template>
  <div class="dst-backup">
    <!-- 定时备份配置 -->
    <el-card shadow="never" class="mb">
      <template #header><span>定时备份</span></template>
      <el-form label-width="120px" inline>
        <el-form-item label="启用定时备份">
          <el-switch v-model="schedule.enabled" />
        </el-form-item>
        <el-form-item label="每日备份时刻">
          <el-input-number v-model="schedule.backupHour" :min="0" :max="23" />
          <span class="unit">时</span>
        </el-form-item>
        <el-form-item label="保留份数">
          <el-input-number v-model="schedule.keepCount" :min="0" :max="100" />
          <span class="unit">份（超出删最旧）</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="scheduleSaving" @click="saveScheduleAction">保存配置</el-button>
        </el-form-item>
      </el-form>
      <div v-if="schedule.lastRunDate" class="hint">上次定时触发：{{ schedule.lastRunDate }}</div>
    </el-card>

    <!-- 备份操作 -->
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="header">
          <span>备份文件</span>
          <div>
            <el-button size="small" @click="load">刷新</el-button>
            <el-button size="small" type="primary" :loading="creating" @click="create">立即备份</el-button>
          </div>
        </div>
      </template>

      <el-table :data="backups" size="small" v-loading="loading">
        <el-table-column label="文件名" prop="name" min-width="240" />
        <el-table-column label="大小" width="110">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column label="时间" width="180">
          <template #default="{ row }">{{ formatTime(row.lastModified) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="restore(row)">恢复</el-button>
            <a :href="downloadUrl(row)" target="_blank">
              <el-button size="small" link>下载</el-button>
            </a>
            <el-button size="small" type="danger" link @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-alert v-if="taskStatus" :title="taskStatus" :type="taskStatusType" :closable="false" />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import {
  backupDownloadUrl, createBackup, deleteBackup, getBackupTask, getSchedule,
  listBackups, restoreBackup, saveSchedule, type BackupFile, type ScheduleSpec
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const schedule = ref<ScheduleSpec>({ enabled: false, backupHour: 4, keepCount: 10 })
const scheduleSaving = ref(false)
const backups = ref<BackupFile[]>([])
const loading = ref(false)
const creating = ref(false)
const taskStatus = ref('')
const taskStatusType = ref<'info' | 'success' | 'error'>('info')

let timer: number | null = null

function formatSize(bytes: any): string {
  if (bytes > 1024 * 1024 * 1024) return (bytes / 1024 / 1024 / 1024).toFixed(2) + ' GB'
  if (bytes > 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + ' MB'
  return (bytes / 1024).toFixed(0) + ' KB'
}

function formatTime(ms: any): string {
  return new Date(ms).toLocaleString()
}

function downloadUrl(row: any): string {
  return backupDownloadUrl(instanceId.value!, row.name)
}

async function loadSchedule() {
  if (!instanceId.value) return
  try {
    schedule.value = await getSchedule(instanceId.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '读取定时配置失败')
  }
}

async function saveScheduleAction() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  scheduleSaving.value = true
  try {
    schedule.value = await saveSchedule(instanceId.value, schedule.value)
    ElMessage.success('定时备份配置已保存')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    scheduleSaving.value = false
  }
}

async function load() {
  if (!instanceId.value) return
  loading.value = true
  try {
    backups.value = await listBackups(instanceId.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载备份列表失败')
  } finally {
    loading.value = false
  }
}

async function create() {
  if (!instanceId.value) return
  creating.value = true
  taskStatus.value = '备份任务已提交...'
  taskStatusType.value = 'info'
  try {
    const taskId = await createBackup(instanceId.value, schedule.value.keepCount)
    pollTask(taskId, '备份')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交备份失败')
    creating.value = false
  }
}

async function restore(row: any) {
  if (!instanceId.value) return
  try {
    await ElMessageBox.confirm(
      `将用「${row.name}」覆盖当前集群目录（存档/配置全部回滚），且要求服务器已停止。继续？`,
      '恢复备份', { type: 'warning' })
  } catch {
    return
  }
  taskStatus.value = '恢复任务已提交...'
  taskStatusType.value = 'info'
  try {
    const taskId = await restoreBackup(instanceId.value, row.name)
    pollTask(taskId, '恢复')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交恢复失败')
  }
}

function pollTask(taskId: string, label: string) {
  const startedAt = Date.now()
  timer = window.setInterval(async () => {
    try {
      const task = await getBackupTask(taskId)
      if (task.status === 'SUCCESS') {
        taskStatus.value = `${label}完成`
        taskStatusType.value = 'success'
        creating.value = false
        clearInterval(timer!)
        await load()
      } else if (['FAILED', 'CANCELLED', 'TIMEOUT'].includes(task.status)) {
        taskStatus.value = `${label}失败：${task.errorMessage ?? task.status}`
        taskStatusType.value = 'error'
        creating.value = false
        clearInterval(timer!)
      } else if (Date.now() - startedAt > 11 * 60_000) {
        taskStatus.value = `${label}仍在进行，请稍后刷新`
        creating.value = false
        clearInterval(timer!)
      } else {
        taskStatus.value = `${label}进行中（${task.progress ?? '?'}%）...`
      }
    } catch { /* 重试 */ }
  }, 3000)
}

async function remove(row: any) {
  if (!instanceId.value) return
  try {
    await ElMessageBox.confirm(`确认删除备份「${row.name}」？`, '删除备份', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteBackup(instanceId.value, row.name)
    ElMessage.success('已删除')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '删除失败')
  }
}

onMounted(() => {
  loadSchedule()
  load()
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<style lang="scss" scoped>
.dst-backup {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .unit {
    margin-left: 6px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .hint {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
}
</style>
