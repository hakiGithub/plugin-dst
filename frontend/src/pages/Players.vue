<template>
  <div class="dst-players">
    <el-tabs v-model="activeTab">
      <el-tab-pane label="在线玩家" name="online">
        <el-card shadow="never">
          <template #header>
            <div class="header">
              <span>在线玩家（经控制台查询 TheNet:GetClientTable()）</span>
              <el-button size="small" :loading="queryLoading" @click="queryOnline">查询在线玩家</el-button>
            </div>
          </template>
          <el-table v-if="onlinePlayers.length" :data="onlinePlayers" size="small">
            <el-table-column label="#" type="index" width="60" />
            <el-table-column label="用户 ID" min-width="160">
              <template #default="{ row }">
                <el-link :href="`https://accounts.klei.com/account?steamid=${row.uid}`" target="_blank" type="primary">
                  {{ row.uid }}
                </el-link>
              </template>
            </el-table-column>
            <el-table-column label="昵称" prop="nickname" min-width="140" />
            <el-table-column label="角色" prop="prefab" width="140" />
          </el-table>
          <pre v-else class="online-output">{{ onlineOutput || '点击"查询在线玩家"获取（需服务器运行中）' }}</pre>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="管理员名单" name="admin">
        <NameListEditor :instance-id="instanceId" type="admin"
          title="adminlist.txt（每行一个 Klei 用户 ID，KU_xxxx）"
          add-placeholder="KU_xxxxxxxx" />
      </el-tab-pane>

      <el-tab-pane label="白名单" name="whitelist">
        <NameListEditor :instance-id="instanceId" type="whitelist"
          title="whitelist.txt（仅白名单玩家可加入；与 cluster.ini 的 whitelist_slots 配合生效）"
          add-placeholder="KU_xxxxxxxx" />
      </el-tab-pane>

      <el-tab-pane label="黑名单" name="block">
        <NameListEditor :instance-id="instanceId" type="block"
          title="blocklist.txt（黑名单玩家无法加入服务器）"
          add-placeholder="KU_xxxxxxxx" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import { getQueryResult, submitQuery, ONLINE_PLAYERS_LUA } from '@/api/dst'
import NameListEditor from '@/components/NameListEditor.vue'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const activeTab = ref('online')
const queryLoading = ref(false)
const onlineOutput = ref('')
const onlinePlayers = ref<{ uid: string; nickname: string; prefab: string }[]>([])

let timer: number | null = null

interface OnlineRow {
  uid: string
  nickname: string
  prefab: string
}

function parseOnlineOutput(output: string): OnlineRow[] {
  const rows: OnlineRow[] = []
  const seen = new Set<string>()
  for (const line of output.split('\n')) {
    const m = /playerlist 99999999 \[\d+\] (KU_.+) <-@dmp@-> (.*) <-@dmp@-> (.+)/.exec(line)
    if (!m || seen.has(m[1])) continue
    seen.add(m[1])
    rows.push({ uid: m[1], nickname: m[2], prefab: m[3] })
  }
  return rows
}

async function queryOnline() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  queryLoading.value = true
  onlineOutput.value = ''
  onlinePlayers.value = []
  try {
    const taskId = await submitQuery(instanceId.value, ONLINE_PLAYERS_LUA)
    ElMessage.info('查询已提交，等待服务器输出...')
    const startedAt = Date.now()
    timer = window.setInterval(async () => {
      try {
        const task = await getQueryResult(taskId)
        if (task.status === 'COMPLETED') {
          onlineOutput.value = task.result?.output ?? '(无输出)'
          onlinePlayers.value = parseOnlineOutput(onlineOutput.value)
          if (!onlinePlayers.value.length) ElMessage.info('当前无在线玩家（或未捕获输出）')
          queryLoading.value = false
          clearInterval(timer!)
        } else if (['FAILED', 'CANCELLED'].includes(task.status)) {
          onlineOutput.value = task.errorMessage ?? '查询失败'
          queryLoading.value = false
          clearInterval(timer!)
        } else if (Date.now() - startedAt > 60_000) {
          queryLoading.value = false
          clearInterval(timer!)
          ElMessage.warning('查询超时，请稍后在任务中心查看')
        }
      } catch { /* 重试 */ }
    }, 2000)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '查询提交失败')
    queryLoading.value = false
  }
}

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<style lang="scss" scoped>
.dst-players {
  padding: 16px;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.online-output {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  font-size: 12px;
}
</style>
