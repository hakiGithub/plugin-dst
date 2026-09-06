<template>
  <div class="dst-player-stats">
    <el-card shadow="never" class="mb">
      <div class="toolbar">
        <el-radio-group v-model="range" @change="load">
          <el-radio-button label="24h">最近 24 小时</el-radio-button>
          <el-radio-button label="3d">最近 3 天</el-radio-button>
          <el-radio-button label="7d">最近 7 天</el-radio-button>
          <el-radio-button label="30d">最近 30 天</el-radio-button>
        </el-radio-group>
        <el-button size="small" @click="load">刷新</el-button>
      </div>
    </el-card>

    <el-tabs v-model="activeTab" @tab-change="(tab: any) => onTabChange(String(tab))">
      <el-tab-pane label="在线甘特图" name="gantt">
        <el-card shadow="never">
          <div ref="ganttChart" class="chart chart-gantt" v-loading="loading" />
          <div v-if="!gantt.length && !loading" class="empty">所选时间范围内没有玩家在线记录（采样默认 5 分钟一次）</div>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="在线统计" name="statistics">
        <el-card shadow="never" class="mb">
          <div ref="countChart" class="chart" v-loading="loading" />
        </el-card>
        <el-card shadow="never">
          <template #header><span>在线时长排行（累计）</span></template>
          <el-table :data="statistics.onlineTime.slice(0, 10)" size="small">
            <el-table-column label="#" type="index" width="60" />
            <el-table-column label="昵称" prop="nickname" min-width="140" />
            <el-table-column label="UID" prop="uid" min-width="160" />
            <el-table-column label="在线时长" width="140">
              <template #default="{ row }">{{ formatDuration(row.onlineMs) }}</template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="聊天记录" name="chat">
        <el-card shadow="never" v-loading="loading">
          <div class="toolbar">
            <el-input-number v-model="chatLines" :min="10" :max="500" :step="50" />
            <span class="unit">行</span>
            <el-checkbox v-model="chatNeedTime">换算绝对时间</el-checkbox>
            <el-button size="small" @click="load">刷新</el-button>
          </div>
          <el-table :data="chat" size="small" max-height="520">
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ row.absoluteTime ?? row.time }}</template>
            </el-table-column>
            <el-table-column label="类型" width="140">
              <template #default="{ row }">
                <el-tag size="small" :type="chatTypeTag(row.type)">{{ row.type }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="玩家" prop="nickname" width="140" />
            <el-table-column label="内容" prop="message" min-width="300" />
          </el-table>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="历史玩家" name="uidmap">
        <el-card shadow="never">
          <div class="toolbar">
            <el-input v-model="uidQuery" placeholder="搜索 UID / 昵称" style="width: 320px" clearable
              @keyup.enter="loadUidMap" />
            <el-button @click="loadUidMap">搜索</el-button>
          </div>
          <el-table :data="uidMap" size="small" v-loading="uidLoading">
            <el-table-column label="昵称" prop="nickname" min-width="140" />
            <el-table-column label="UID" prop="uid" min-width="160" />
            <el-table-column label="最近在线" width="180">
              <template #default="{ row }">{{ new Date(row.lastSeen).toLocaleString() }}</template>
            </el-table-column>
            <el-table-column label="实例" prop="instanceId" width="120" />
          </el-table>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="采样配置" name="config">
        <el-card shadow="never">
          <el-form label-width="120px" inline>
            <el-form-item label="采样间隔">
              <el-input-number v-model="sampling.intervalMinutes" :min="1" :max="60" />
              <span class="unit">分钟（即甘特图粒度）</span>
            </el-form-item>
            <el-form-item label="数据保留">
              <el-input-number v-model="sampling.retentionDays" :min="1" :max="365" />
              <span class="unit">天</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="saving" @click="saveSampling">保存</el-button>
            </el-form-item>
          </el-form>
          <div class="hint">采样数据存于插件专属表，按保留天数自动清理；uid→昵称映射永久保留。</div>
        </el-card>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import {
  getSamplingConfig, getPlayerChat, getPlayerGantt, getPlayerStatistics, saveSamplingConfig,
  searchUidMap, type ChatMessage, type GanttEntry, type StatPoint, type UidMapEntry,
  type OnlineTimeEntry, type SamplingConfig
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const activeTab = ref('gantt')
const range = ref('7d')
const loading = ref(false)
const saving = ref(false)
const uidLoading = ref(false)

const gantt = ref<GanttEntry[]>([])
const statistics = reactive<{ countSeries: StatPoint[]; onlineTime: OnlineTimeEntry[] }>({
  countSeries: [], onlineTime: []
})
const chat = ref<ChatMessage[]>([])
const uidMap = ref<UidMapEntry[]>([])
const uidQuery = ref('')
const chatLines = ref(200)
const chatNeedTime = ref(true)
const sampling = ref<SamplingConfig>({ intervalMinutes: 5, retentionDays: 30 })

function fromTsOf(): number {
  const hours: Record<string, number> = { '24h': 24, '3d': 72, '7d': 168, '30d': 720 }
  return Date.now() - (hours[range.value] ?? 168) * 3600_000
}

// ========== 甘特图（ECharts custom series） ==========

const ganttChart = ref<HTMLElement>()
let ganttInstance: echarts.ECharts | null = null
const countChart = ref<HTMLElement>()
let countInstance: echarts.ECharts | null = null

function uidColor(uid: string): string {
  let hash = 0
  for (let i = 0; i < uid.length; i++) hash = (hash * 31 + uid.charCodeAt(i)) & 0xffffff
  return `hsl(${hash % 360}, 60%, 55%)`
}

function renderGantt() {
  if (!ganttChart.value) return
  ganttInstance = ganttInstance ?? echarts.init(ganttChart.value)
  const names = [...new Set(gantt.value.map(e => e.nickname || e.uid))]
  const data = gantt.value.map(e => ({
    name: e.nickname || e.uid,
    value: [names.indexOf(e.nickname || e.uid), e.startTime, e.endTime, e.durationMs],
    itemStyle: { color: uidColor(e.uid) }
  }))
  ganttInstance.setOption({
    tooltip: {
      formatter: (p: any) => {
        const [_, start, end] = p.value
        const mins = Math.round((end - start) / 60000)
        return `${p.name}<br/>${new Date(start).toLocaleString()} ~ ${new Date(end).toLocaleString()}<br/>约 ${mins} 分钟`
      }
    },
    grid: { left: 110, right: 30, top: 20, bottom: 50 },
    xAxis: { type: 'time' },
    yAxis: { type: 'category', data: names, inverse: true },
    dataZoom: [{ type: 'slider', xAxisIndex: 0 }],
    series: [{
      type: 'custom',
      renderItem: (params: any, api: any) => {
        const categoryIndex = api.value(0)
        const start = api.coord([api.value(1), categoryIndex])
        const end = api.coord([api.value(2), categoryIndex])
        const height = api.size([0, 1])[1] * 0.6
        const rect = echarts.graphic.clipRectByRect(
          { x: start[0], y: start[1] - height / 2, width: Math.max(end[0] - start[0], 1), height },
          { x: params.coordSys.x, y: params.coordSys.y, width: params.coordSys.width, height: params.coordSys.height })
        return rect && { type: 'rect', transition: ['shape'], shape: rect, style: api.style() }
      },
      encode: { x: [1, 2], y: 0 },
      data
    }]
  }, true)
}

function renderCount() {
  if (!countChart.value) return
  countInstance = countInstance ?? echarts.init(countChart.value)
  countInstance.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 50, right: 30, top: 30, bottom: 50 },
    xAxis: { type: 'time' },
    yAxis: { type: 'value', minInterval: 1, name: '在线人数' },
    dataZoom: [{ type: 'slider', xAxisIndex: 0 }],
    series: [{
      name: '在线人数',
      type: 'line',
      step: 'middle',
      data: statistics.countSeries.map(p => [p.ts, p.onlineCount]),
      areaStyle: { opacity: 0.15 }
    }]
  }, true)
}

function onTabChange(tab: string) {
  nextTick(() => {
    if (tab === 'gantt') { renderGantt() }
    if (tab === 'statistics') { renderCount() }
  })
}

function handleResize() {
  ganttInstance?.resize()
  countInstance?.resize()
}

function formatDuration(ms: number): string {
  const minutes = Math.round(ms / 60000)
  if (minutes < 60) return `${minutes} 分钟`
  const h = Math.floor(minutes / 60)
  return `${h} 小时 ${minutes % 60} 分钟`
}

function chatTypeTag(type: string): 'success' | 'warning' | 'info' {
  if (type.includes('Whisper')) return 'warning'
  if (type.includes('Announcement')) return 'info'
  return 'success'
}

async function load() {
  if (!instanceId.value) return
  loading.value = true
  const fromTs = fromTsOf()
  try {
    if (activeTab.value === 'gantt' || activeTab.value === 'statistics') {
      gantt.value = await getPlayerGantt(instanceId.value, fromTs)
      const stats = await getPlayerStatistics(instanceId.value, fromTs)
      statistics.countSeries = stats.countSeries ?? []
      statistics.onlineTime = stats.onlineTime ?? []
      await nextTick()
      if (activeTab.value === 'gantt') renderGantt()
      else renderCount()
    } else if (activeTab.value === 'chat') {
      chat.value = await getPlayerChat(instanceId.value, chatLines.value, chatNeedTime.value)
    } else if (activeTab.value === 'config') {
      sampling.value = await getSamplingConfig()
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

async function loadUidMap() {
  if (!instanceId.value) return
  uidLoading.value = true
  try {
    uidMap.value = await searchUidMap(undefined, uidQuery.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '搜索失败')
  } finally {
    uidLoading.value = false
  }
}

async function saveSampling() {
  saving.value = true
  try {
    sampling.value = await saveSamplingConfig(sampling.value)
    ElMessage.success('采样配置已保存')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  load()
  loadUidMap()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  ganttInstance?.dispose()
  countInstance?.dispose()
})
</script>

<style lang="scss" scoped>
.dst-player-stats {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .toolbar {
    display: flex;
    align-items: center;
    gap: 12px;
  }

  .chart {
    width: 100%;
    height: 420px;
  }

  .chart-gantt {
    min-height: 420px;
  }

  .empty {
    text-align: center;
    color: var(--el-text-color-secondary);
    padding: 40px 0;
  }

  .unit {
    margin-left: 6px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }
}
</style>
