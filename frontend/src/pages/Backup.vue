<template>
  <div class="dst-backup">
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
      <div class="hint">定时备份已迁移至「定时任务」页统一管理；恢复任务会先自动创建一份安全备份。</div>
    </el-card>

    <!-- DST 原生回档快照 -->
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="header">
          <span>回档快照（DST 原生 session）</span>
          <el-button size="small" @click="loadSnapshots">刷新</el-button>
        </div>
      </template>
      <el-alert type="info" :closable="false" class="mb"
        title="回档 = 恢复更近的快照文件。删除运行中实例的快照会先优雅关服、删后自动启动；保留数量由 cluster.ini 的 max_snapshots 控制。" />
      <el-table :data="snapshots" size="small" v-loading="snapshotsLoading">
        <el-table-column label="分片" width="110">
          <template #default="{ row }">{{ row.shard === 'Master' ? '地面' : '洞穴' }}</template>
        </el-table-column>
        <el-table-column label="快照名" prop="name" width="160" />
        <el-table-column label="大小" width="110">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column label="时间" width="180">
          <template #default="{ row }">{{ formatTime(row.lastModified) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button size="small" type="danger" link @click="removeSnapshot(row)">删除</el-button>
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
  backupDownloadUrl, createBackup, deleteBackup, deleteSnapshot, getBackupTask,
  listBackups, listSnapshots, restoreBackup, type BackupFile, type SnapshotFile
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const backups = ref<BackupFile[]>([])
const snapshots = ref<SnapshotFile[]>([])
const loading = ref(false)
const snapshotsLoading = ref(false)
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

async function loadSnapshots() {
  if (!instanceId.value) return
  snapshotsLoading.value = true
  try {
    snapshots.value = await listSnapshots(instanceId.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载快照列表失败')
  } finally {
    snapshotsLoading.value = false
  }
}

async function create() {
  if (!instanceId.value) return
  creating.value = true
  taskStatus.value = '备份任务已提交...'
  taskStatusType.value = 'info'
  try {
    const taskId = await createBackup(instanceId.value)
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
      `将先用当前存档自动创建一份安全备份，再用「${row.name}」覆盖集群目录（存档/配置全部回滚），且要求服务器已停止。继续？`,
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
      if (task.status === 'COMPLETED') {
        taskStatus.value = `${label}完成`
        taskStatusType.value = 'success'
        creating.value = false
        clearInterval(timer!)
        await load()
      } else if (['FAILED', 'CANCELLED'].includes(task.status)) {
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

async function removeSnapshot(row: any) {
  if (!instanceId.value) return
  try {
    await ElMessageBox.confirm(
      `确认删除 ${row.shard === 'Master' ? '地面' : '洞穴'} 分片的回档快照「${row.name}」？运行中实例会先关服、删后自动启动。`,
      '删除快照', { type: 'warning' })
  } catch {
    return
  }
  try {
    await deleteSnapshot(instanceId.value, row.name)
    ElMessage.success('已删除')
    await loadSnapshots()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '删除快照失败')
  }
}

onMounted(() => {
  load()
  loadSnapshots()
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

  .hint {
    margin-top: 8px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
}
</style>
