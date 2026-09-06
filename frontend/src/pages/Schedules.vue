<template>
  <div class="dst-schedules">
    <el-alert type="info" :closable="false" class="mb"
      title="定时计划由平台统一调度（可查看运行历史/手动触发）。配置即计划：保存即创建/更新平台计划，停用即删除。" />

    <div v-loading="loading" class="cards">
      <!-- 定时备份 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>定时备份</span>
            <card-actions @save="save('backup')" @trigger="trigger('backup')"
              @history="openHistory('backup')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="启用">
            <el-switch v-model="form.backup.enabled" />
          </el-form-item>
          <el-form-item label="每日时刻">
            <el-time-picker v-model="form.backup.time" format="HH:mm" value-format="HH:mm" placeholder="HH:mm" />
          </el-form-item>
          <el-form-item label="保留份数">
            <el-input-number v-model="form.backup.keepCount" :min="0" :max="100" />
          </el-form-item>
        </el-form>
      </el-card>

      <!-- 定时重启 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>定时重启</span>
            <card-actions @save="save('restart')" @trigger="trigger('restart')"
              @history="openHistory('restart')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="启用">
            <el-switch v-model="form.restart.enabled" />
          </el-form-item>
          <el-form-item label="每日时刻">
            <el-time-picker v-model="form.restart.time" format="HH:mm" value-format="HH:mm" placeholder="HH:mm" />
          </el-form-item>
          <div class="hint">提前 1 分钟以系统消息播报后重启。</div>
        </el-form>
      </el-card>

      <!-- 定时公告 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>定时公告</span>
            <card-actions @save="save('announce')" @trigger="trigger('announce')"
              @history="openHistory('announce')" />
          </div>
        </template>
        <div v-for="(item, i) in form.announce.items" :key="i" class="announce-row">
          <el-input v-model="item.content" placeholder="公告内容（引号会被自动剥除）" style="flex: 1" />
          <el-input-number v-model="item.intervalMinutes" :min="1" :max="59" controls-position="right" />
          <span class="unit">分钟/次</span>
          <el-button size="small" type="danger" link @click="form.announce.items.splice(i, 1)">移除</el-button>
        </div>
        <el-button size="small" @click="form.announce.items.push({ content: '', intervalMinutes: 5 })">
          添加公告
        </el-button>
      </el-card>

      <!-- 定时启停 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>定时启停</span>
            <card-actions @save="save('startstop')" @trigger="trigger('startstop')"
              @history="openHistory('startstop')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="每日启动">
            <el-time-picker v-model="form.startstop.startTime" format="HH:mm" value-format="HH:mm"
              placeholder="留空不启用" />
          </el-form-item>
          <el-form-item label="每日停止">
            <el-time-picker v-model="form.startstop.stopTime" format="HH:mm" value-format="HH:mm"
              placeholder="留空不启用" />
          </el-form-item>
          <div class="hint">停止前 1 分钟播报；清空时刻即停用对应计划。</div>
        </el-form>
      </el-card>

      <!-- 智能更新 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>智能更新</span>
            <card-actions @save="save('smart-update')" @trigger="trigger('smart-update')"
              @history="openHistory('smart-update')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="启用">
            <el-switch v-model="form.smartUpdate.enabled" />
          </el-form-item>
          <el-form-item label="检查时刻">
            <el-time-picker v-model="form.smartUpdate.time" format="HH:mm" value-format="HH:mm" placeholder="HH:mm" />
          </el-form-item>
          <el-form-item>
            <el-button size="small" :loading="checking" @click="runCheck">立即检查版本</el-button>
          </el-form-item>
        </el-form>
        <div class="hint">
          {{ smartUpdateHint }}
        </div>
      </el-card>

      <!-- 自动重置 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>自动重置世界</span>
            <card-actions @save="save('autoReset')" @trigger="trigger('autoReset')"
              @history="openHistory('autoReset')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="启用">
            <el-switch v-model="form.autoReset.enabled" />
          </el-form-item>
          <el-form-item label="每日时刻">
            <el-time-picker v-model="form.autoReset.time" format="HH:mm" value-format="HH:mm" placeholder="HH:mm" />
          </el-form-item>
          <el-form-item label="无视空闲">
            <el-switch v-model="form.autoReset.force" />
          </el-form-item>
          <el-form-item label="无人天数">
            <el-input-number v-model="form.autoReset.days" :min="1" :max="365" />
            <span class="unit">天（非无视空闲时要求无人满 N 天）</span>
          </el-form-item>
        </el-form>
        <div class="hint">注入 c_regenerateworld() 游戏内重新生成世界（不删世界配置）；启用即按时刻重置，请谨慎。</div>
      </el-card>

      <!-- 自动保活 -->
      <el-card shadow="never" class="mb">
        <template #header>
          <div class="header">
            <span>自动保活（假死重启）</span>
            <card-actions @save="save('keepalive')" @trigger="trigger('keepalive')"
              @history="openHistory('keepalive')" />
          </div>
        </template>
        <el-form label-width="110px" inline>
          <el-form-item label="启用">
            <el-switch v-model="form.keepalive.enabled" />
          </el-form-item>
          <el-form-item label="检查间隔">
            <el-input-number v-model="form.keepalive.intervalMinutes" :min="1" :max="59" />
            <span class="unit">分钟</span>
          </el-form-item>
        </el-form>
        <div class="hint">
          双信号（进程存在 + 日志心跳）都异常才自动重启；默认关闭。pause_when_empty 开启时空场日志本就停滞，请观察运行历史确认无误报后再长期启用。
        </div>
      </el-card>
    </div>

    <!-- 运行历史抽屉 -->
    <el-drawer v-model="history.visible" :title="`运行历史 — ${history.type}`" size="560px" destroy-on-close>
      <el-table :data="history.plans" size="small" highlight-current-row @current-change="selectPlan">
        <el-table-column label="计划" prop="name" min-width="180" />
        <el-table-column label="cron" prop="cron" width="130" />
        <el-table-column label="上次结果" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.lastRunStatus" :type="runStatusType(row.lastRunStatus)" size="small">
              {{ row.lastRunStatus }}
            </el-tag>
            <span v-else>从未触发</span>
          </template>
        </el-table-column>
      </el-table>
      <template v-if="history.planId">
        <div class="section-title">触发记录</div>
        <el-table :data="history.runs" size="small" v-loading="history.runsLoading"
          highlight-current-row @current-change="selectRun">
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="runStatusType(row.status)" size="small">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="开始时间" prop="startTime" min-width="160" />
          <el-table-column label="错误" prop="errorMessage" min-width="140" show-overflow-tooltip />
        </el-table>
        <template v-if="history.runId">
          <div class="section-title">执行日志</div>
          <pre class="logs">{{ history.logs.map(l => `[${l.createTime}] ${l.message}`).join('\n') || '（无日志）' }}</pre>
        </template>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, defineComponent, h, onMounted, reactive, ref } from 'vue'
import { ElButton, ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import {
  checkSmartUpdate, getSchedules, getScheduleRunLogs, getScheduleRuns, saveScheduleType,
  saveSmartUpdate, triggerScheduleType, type SchedulePlan, type ScheduleTypeConfig
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const loading = ref(false)
const checking = ref(false)

// 各类型表单值（time 由 cron 的 hour/minute 拼回）
const form = reactive({
  backup: { enabled: false, time: '04:00', keepCount: 10 },
  restart: { enabled: false, time: '05:00' },
  announce: { items: [] as { content: string; intervalMinutes: number }[] },
  startstop: { startTime: null as string | null, stopTime: null as string | null },
  smartUpdate: { enabled: false, time: '04:00', lastCheckTime: null as string | null, lastCheckResult: null as string | null },
  autoReset: { enabled: false, time: '06:00', force: false, days: 3 },
  keepalive: { enabled: false, intervalMinutes: 5 }
})

const plansByType = reactive<Record<string, SchedulePlan[]>>({})

const smartUpdateHint = computed(() => {
  const s = form.smartUpdate
  const base = '每日检查新版本，仅当实例无人在线时自动执行更新并重启（有人在线则等待变无人）。'
  if (!s.lastCheckResult) return base + '尚未检查过版本。'
  return `${base}上次检查（${s.lastCheckTime ?? '-'}）：${s.lastCheckResult}`
})

async function load() {
  if (!instanceId.value) return
  loading.value = true
  try {
    const data = await getSchedules(instanceId.value)
    applyAggregate(data.types ?? {})
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载定时任务配置失败')
  } finally {
    loading.value = false
  }
}

function applyAggregate(types: Record<string, ScheduleTypeConfig>) {
  const get = (t: string) => types[t]?.config ?? {}

  const backup = get('backup')
  form.backup.enabled = !!backup.enabled
  form.backup.time = `${pad(backup.hour ?? 4)}:${pad(backup.minute ?? 0)}`
  form.backup.keepCount = backup.keepCount ?? 10
  plansByType.backup = types.backup?.plans ?? []

  const restart = get('restart')
  form.restart.enabled = !!restart.enabled
  form.restart.time = `${pad(restart.hour ?? 5)}:${pad(restart.minute ?? 0)}`
  plansByType.restart = types.restart?.plans ?? []

  form.announce.items = (get('announce').items ?? []) as { content: string; intervalMinutes: number }[]
  plansByType.announce = types.announce?.plans ?? []

  const startstop = get('startstop')
  form.startstop.startTime = startstop.startTime ?? null
  form.startstop.stopTime = startstop.stopTime ?? null
  plansByType.startstop = types.startstop?.plans ?? []

  const su = get('smart-update')
  form.smartUpdate.enabled = !!su.enabled
  form.smartUpdate.time = `${pad(su.hour ?? 4)}:${pad(su.minute ?? 0)}`
  form.smartUpdate.lastCheckTime = su.lastCheckTime ?? null
  form.smartUpdate.lastCheckResult = su.lastCheckResult ?? null
  plansByType['smart-update'] = types['smart-update']?.plans ?? []

  const ar = get('autoReset')
  form.autoReset.enabled = !!ar.enabled
  form.autoReset.time = ar.time ?? '06:00'
  form.autoReset.force = !!ar.force
  form.autoReset.days = ar.days ?? 3
  plansByType.autoReset = types.autoReset?.plans ?? []

  const ka = get('keepalive')
  form.keepalive.enabled = !!ka.enabled
  form.keepalive.intervalMinutes = ka.intervalMinutes ?? 5
  plansByType.keepalive = types.keepalive?.plans ?? []
}

function pad(n: number): string {
  return String(n).padStart(2, '0')
}

function splitTime(time: string | null | undefined): { hour: number; minute: number } {
  const m = /^(\d{1,2}):(\d{2})$/.exec(time ?? '') ?? ['0', '4', '0']
  return { hour: parseInt(m[1], 10), minute: parseInt(m[2], 10) }
}

async function save(type: string) {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  try {
    if (type === 'backup') {
      const t = splitTime(form.backup.time)
      await saveScheduleType(instanceId.value, type, {
        enabled: form.backup.enabled, hour: t.hour, minute: t.minute, keepCount: form.backup.keepCount
      })
    } else if (type === 'restart') {
      const t = splitTime(form.restart.time)
      await saveScheduleType(instanceId.value, type, { enabled: form.restart.enabled, hour: t.hour, minute: t.minute })
    } else if (type === 'announce') {
      await saveScheduleType(instanceId.value, type, { items: form.announce.items })
    } else if (type === 'startstop') {
      await saveScheduleType(instanceId.value, type, {
        startTime: form.startstop.startTime, stopTime: form.startstop.stopTime
      })
    } else if (type === 'smart-update') {
      const t = splitTime(form.smartUpdate.time)
      await saveSmartUpdate(instanceId.value, { enabled: form.smartUpdate.enabled, hour: t.hour, minute: t.minute })
    } else if (type === 'autoReset') {
      await saveScheduleType(instanceId.value, type, {
        enabled: form.autoReset.enabled, time: form.autoReset.time,
        force: form.autoReset.force, days: form.autoReset.days
      })
    } else if (type === 'keepalive') {
      await saveScheduleType(instanceId.value, type, {
        enabled: form.keepalive.enabled, intervalMinutes: form.keepalive.intervalMinutes
      })
    }
    ElMessage.success('已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  }
}

async function trigger(type: string) {
  if (!instanceId.value) return
  try {
    const runIds = await triggerScheduleType(instanceId.value, type)
    if (!runIds.length) {
      ElMessage.info('该类型没有已启用的计划')
      return
    }
    ElMessage.success(`已触发 ${runIds.length} 个计划`)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '触发失败')
  }
}

async function runCheck() {
  if (!instanceId.value) return
  checking.value = true
  try {
    const result = await checkSmartUpdate(instanceId.value)
    form.smartUpdate.lastCheckResult = result.message
    form.smartUpdate.lastCheckTime = new Date().toISOString()
    ElMessage.info(result.message)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '版本检查失败')
  } finally {
    checking.value = false
  }
}

// ========== 运行历史 ==========

const history = reactive({
  visible: false,
  type: '',
  plans: [] as SchedulePlan[],
  planId: '',
  runs: [] as any[],
  runsLoading: false,
  runId: '',
  logs: [] as { message: string; level: string; createTime: string }[]
})

function openHistory(type: string) {
  history.type = type
  history.plans = plansByType[type] ?? []
  history.planId = ''
  history.runs = []
  history.runId = ''
  history.logs = []
  history.visible = true
}

function runStatusType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCEEDED' || status === 'COMPLETED') return 'success'
  if (status === 'RUNNING') return 'warning'
  if (status === 'FAILED') return 'danger'
  return 'info'
}

async function selectPlan(plan: SchedulePlan | null) {
  history.planId = plan?.planId ?? ''
  history.runs = []
  history.runId = ''
  history.logs = []
  if (!history.planId) return
  history.runsLoading = true
  try {
    const page = await getScheduleRuns(history.planId)
    history.runs = page.records ?? []
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载触发记录失败')
  } finally {
    history.runsLoading = false
  }
}

async function selectRun(run: any) {
  history.runId = run?.id ?? ''
  history.logs = []
  if (!history.runId) return
  try {
    history.logs = await getScheduleRunLogs(history.runId)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载日志失败')
  }
}

// ========== 卡片操作按钮组（局部函数式组件） ==========

const CardActions = defineComponent({
  name: 'CardActions',
  emits: ['save', 'trigger', 'history'],
  setup(_props, { emit }) {
    return () => h('span', { class: 'card-actions' }, [
      h(ElButton, { size: 'small', onClick: () => emit('trigger') }, { default: () => '手动触发' }),
      h(ElButton, { size: 'small', onClick: () => emit('history') }, { default: () => '运行历史' }),
      h(ElButton, { size: 'small', type: 'primary', onClick: () => emit('save') }, { default: () => '保存' })
    ])
  }
})

onMounted(load)
</script>

<style lang="scss" scoped>
.dst-schedules {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;

    :deep(.card-actions) {
      display: inline-flex;
      gap: 8px;
    }
  }

  .announce-row {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 8px;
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

  .section-title {
    margin: 16px 0 8px;
    font-weight: 600;
  }

  .logs {
    max-height: 260px;
    overflow: auto;
    padding: 8px;
    background: var(--el-fill-color-light);
    border-radius: 4px;
    font-size: 12px;
    white-space: pre-wrap;
  }
}
</style>
