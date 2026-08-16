<template>
  <div class="dst-console">
    <!-- 实例状态与启停 -->
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="card-header">
          <span>服务器状态</span>
          <el-tag :type="statusTagType" size="small">{{ statusDesc || '未知' }}</el-tag>
        </div>
      </template>
      <div class="actions">
        <el-button type="success" :loading="actionLoading" @click="onStart">启动</el-button>
        <el-button type="warning" :loading="actionLoading" @click="onGracefulShutdown">优雅关服（存档）</el-button>
        <el-button type="danger" :loading="actionLoading" @click="onStop">强制停止</el-button>
        <el-button :loading="actionLoading" @click="onRestart">重启</el-button>
        <el-button type="primary" plain :loading="updateLoading" @click="onGameUpdate">游戏更新</el-button>
        <el-button @click="refreshStatus">刷新状态</el-button>
      </div>
      <div v-if="!instanceId" class="no-instance">
        未获取到实例信息（请从主应用实例页进入本插件页面）
      </div>
    </el-card>

    <!-- 广播与命令 -->
    <el-card shadow="never" class="mb">
      <template #header><span>游戏内操作</span></template>
      <div class="broadcast-row">
        <el-input v-model="broadcastText" placeholder="全服广播内容" clearable @keyup.enter="onBroadcast" />
        <el-button type="primary" :loading="broadcastLoading" @click="onBroadcast">广播</el-button>
      </div>
      <div class="broadcast-row">
        <el-input v-model="commandText" placeholder="控制台 Lua 命令，如 c_listallplayers()" clearable @keyup.enter="onCommand" />
        <el-button :loading="commandLoading" @click="onCommand">发送（无输出）</el-button>
        <el-button :loading="queryLoading" @click="onQuery">查询（带输出）</el-button>
      </div>
      <el-alert v-if="queryOutput" :title="`查询结果（${queryShard} 分片）`" type="info" :closable="false" class="mb0">
        <pre class="query-output">{{ queryOutput }}</pre>
      </el-alert>
    </el-card>

    <!-- 服务器日志 -->
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>服务器日志</span>
          <el-button size="small" @click="refreshLogs">刷新日志</el-button>
        </div>
      </template>
      <pre class="server-log">{{ logs || '暂无日志' }}</pre>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import {
  broadcast, getInstanceStatus, getLogs, getQueryResult, gracefulShutdown,
  restartInstance, sendCommand, startInstance, stopInstance, submitGameUpdate, submitQuery
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const statusDesc = ref<string>('')
const actionLoading = ref(false)
const broadcastText = ref('')
const broadcastLoading = ref(false)
const commandText = ref('')
const commandLoading = ref(false)
const queryLoading = ref(false)
const queryOutput = ref('')
const queryShard = ref('master')
const logs = ref('')

let statusTimer: number | null = null
let queryTimer: number | null = null

const statusTagType = computed(() => {
  const desc = statusDesc.value
  if (desc?.includes('运行')) return 'success'
  if (desc?.includes('停止')) return 'info'
  if (desc) return 'danger'
  return 'info'
})

async function withInstance(fn: (id: number) => Promise<unknown>) {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  await fn(instanceId.value)
}

async function refreshStatus() {
  await withInstance(async id => {
    try {
      const data = await getInstanceStatus(id)
      statusDesc.value = data?.runStatusDesc ?? ''
    } catch (e: any) {
      statusDesc.value = ''
      ElMessage.error(e?.message ?? '获取状态失败')
    }
  })
}

async function doAction(fn: (id: number) => Promise<unknown>, successText: string) {
  actionLoading.value = true
  try {
    await withInstance(fn)
    ElMessage.success(successText)
    await refreshStatus()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '操作失败')
  } finally {
    actionLoading.value = false
  }
}

const onStart = () => doAction(startInstance, '启动指令已下发')
const onStop = () => doAction(stopInstance, '停止指令已下发')
const onRestart = () => doAction(restartInstance, '重启指令已下发')

const updateLoading = ref(false)

/** 游戏更新：提交 game-update 任务（steamcmd 更新 + 校验，1~5 分钟） */
async function onGameUpdate() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  try {
    await ElMessageBox.confirm('将执行 LGSM 标准更新（steamcmd 更新 + 文件校验），通常需要 1~5 分钟。建议停服后执行。继续？', '游戏更新', { type: 'warning' })
  } catch {
    return
  }
  updateLoading.value = true
  try {
    const taskId = await submitGameUpdate(instanceId.value)
    ElMessage.info('更新任务已提交，可在任务中心跟踪进度')
    const startedAt = Date.now()
    const timer = window.setInterval(async () => {
      try {
        const task = await getQueryResult(taskId)
        if (task.status === 'SUCCESS') {
          ElMessage.success('游戏更新完成')
          updateLoading.value = false
          clearInterval(timer)
        } else if (['FAILED', 'CANCELLED', 'TIMEOUT'].includes(task.status)) {
          ElMessage.error('游戏更新失败：' + (task.errorMessage ?? task.status))
          updateLoading.value = false
          clearInterval(timer)
        } else if (Date.now() - startedAt > 16 * 60_000) {
          updateLoading.value = false
          clearInterval(timer)
        }
      } catch { /* 重试 */ }
    }, 5000)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交更新失败')
    updateLoading.value = false
  }
}

async function onGracefulShutdown() {
  try {
    await ElMessageBox.confirm('将向服务器注入 c_shutdown(true)，存档后关闭游戏进程。继续？', '优雅关服', { type: 'warning' })
  } catch {
    return
  }
  await doAction(gracefulShutdown, '关服命令已发送')
}

async function onBroadcast() {
  if (!broadcastText.value.trim()) {
    ElMessage.warning('请输入广播内容')
    return
  }
  broadcastLoading.value = true
  try {
    await withInstance(id => broadcast(id, broadcastText.value.trim()))
    ElMessage.success('广播已发送')
    broadcastText.value = ''
  } catch (e: any) {
    ElMessage.error(e?.message ?? '广播失败')
  } finally {
    broadcastLoading.value = false
  }
}

async function onCommand() {
  if (!commandText.value.trim()) {
    ElMessage.warning('请输入控制台命令')
    return
  }
  commandLoading.value = true
  try {
    await withInstance(id => sendCommand(id, commandText.value.trim()))
    ElMessage.success('命令已发送')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '命令发送失败')
  } finally {
    commandLoading.value = false
  }
}

/** 控制台查询：提交任务后轮询结果 */
async function onQuery() {
  if (!commandText.value.trim()) {
    ElMessage.warning('请输入控制台命令')
    return
  }
  queryLoading.value = true
  queryOutput.value = ''
  queryShard.value = 'master'
  try {
    const id = instanceId.value!
    const taskId = await submitQuery(id, commandText.value.trim())
    ElMessage.info('查询任务已提交，等待服务器输出...')
    pollQuery(taskId)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '查询提交失败')
    queryLoading.value = false
  }
}

function pollQuery(taskId: string) {
  const startedAt = Date.now()
  queryTimer = window.setInterval(async () => {
    try {
      const task = await getQueryResult(taskId)
      if (task.status === 'SUCCESS') {
        queryOutput.value = task.result?.output ?? '(无输出)'
        queryLoading.value = false
        clearInterval(queryTimer!)
      } else if (task.status === 'FAILED' || task.status === 'CANCELLED' || task.status === 'TIMEOUT') {
        queryOutput.value = task.errorMessage ?? '查询失败'
        queryLoading.value = false
        clearInterval(queryTimer!)
      } else if (Date.now() - startedAt > 60_000) {
        queryOutput.value = '查询超时（60s），请稍后在任务中心查看结果'
        queryLoading.value = false
        clearInterval(queryTimer!)
      }
    } catch {
      /* 网络抖动，继续轮询 */
    }
  }, 2000)
}

async function refreshLogs() {
  await withInstance(async id => {
    try {
      logs.value = (await getLogs(id, 150)) ?? ''
    } catch (e: any) {
      ElMessage.error(e?.message ?? '获取日志失败')
    }
  })
}

onMounted(() => {
  refreshStatus()
  refreshLogs()
  statusTimer = window.setInterval(refreshStatus, 15_000)
})

onBeforeUnmount(() => {
  if (statusTimer) clearInterval(statusTimer)
  if (queryTimer) clearInterval(queryTimer)
})
</script>

<style lang="scss" scoped>
.dst-console {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .mb0 {
    margin-top: 12px;
  }

  .card-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }

  .no-instance {
    margin-top: 12px;
    color: var(--el-text-color-secondary);
    font-size: 13px;
  }

  .broadcast-row {
    display: flex;
    gap: 8px;
    margin-bottom: 8px;

    .el-input {
      flex: 1;
    }
  }

  .query-output {
    margin: 0;
    max-height: 240px;
    overflow: auto;
    white-space: pre-wrap;
    font-size: 12px;
  }

  .server-log {
    margin: 0;
    max-height: 360px;
    overflow: auto;
    white-space: pre-wrap;
    font-size: 12px;
    color: var(--el-text-color-regular);
  }
}
</style>
