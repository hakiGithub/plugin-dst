<template>
  <div class="dst-mods">
    <el-alert type="info" :closable="false" class="mb"
      title="保存后重生成 modoverrides.lua（确定性覆盖，Lua 表不做手改保留）。mod 配置与下载需重启对应分片生效。" />

    <el-tabs v-model="shard" tab-position="left">
      <el-tab-pane label="地面 Master" name="master" />
      <el-tab-pane label="洞穴 Caves" name="caves" />
    </el-tabs>

    <!-- 下载进度条（有活动下载任务时显示） -->
    <el-card v-if="activeTask" shadow="never" class="mb">
      <div class="download-status">
        <span>下载 mod {{ activeModId }}：</span>
        <el-progress class="progress" :percentage="activeTask.progress ?? 0" :status="downloadStatus" />
        <span class="msg">{{ activeTask.progressMessage ?? downloadStatusText }}</span>
      </div>
    </el-card>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="header">
          <span>Mod 列表（{{ shard === 'master' ? '地面' : '洞穴' }}）</span>
          <div class="header-actions">
            <el-button size="small" @click="searchVisible = true">工坊搜索 / 下载</el-button>
            <el-button size="small" type="danger" plain :disabled="!selectedKeys.length"
              @click="removeSelected">批量删除（{{ selectedKeys.length }}）</el-button>
            <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
          </div>
        </div>
      </template>

      <div class="add-row">
        <el-input v-model="newModId" placeholder="创意工坊物品 ID（URL 里的数字，如 1909184218）" style="width: 320px" clearable
          @keyup.enter="addMod" />
        <el-button size="small" @click="addMod">添加</el-button>
      </div>

      <el-table :data="mods" size="small" @selection-change="(rows: any[]) => (selected = rows)">
        <el-table-column type="selection" width="40" :selectable="() => true" />
        <el-table-column label="mod" min-width="180">
          <template #default="{ row }">
            <el-link v-if="workshopIdOf(row)" :href="`https://steamcommunity.com/sharedfiles/filedetails/?id=${workshopIdOf(row)}`"
              target="_blank" type="primary">{{ workshopIdOf(row) }}</el-link>
            <el-tag v-else type="warning" size="small">{{ row.key }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="名称">
          <template #default="{ row }">
            {{ row.title ?? (workshopIdOf(row) ? '（未知，未查询到工坊信息）' : '（特殊键）') }}
          </template>
        </el-table-column>
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" />
          </template>
        </el-table-column>
        <el-table-column width="140" label="操作">
          <template #default="{ row, $index }">
            <el-button v-if="workshopIdOf(row)" size="small" link type="primary" @click="openConfig(row)">配置</el-button>
            <el-button size="small" type="danger" link @click="removeAt($index)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 工坊搜索 / 下载 -->
    <el-dialog v-model="searchVisible" title="创意工坊搜索" width="720px" destroy-on-close>
      <div class="add-row">
        <el-input v-model="searchText" placeholder="关键词；也支持直接粘贴纯数字 ID 查询详情" style="flex: 1" clearable
          @keyup.enter="doSearch" />
        <el-button type="primary" :loading="searching" @click="doSearch">搜索</el-button>
      </div>
      <el-alert v-if="searchError" type="warning" :closable="false" :title="searchError" class="mb" />
      <el-table :data="searchRows" size="small" v-loading="searching" max-height="360">
        <el-table-column label="ID" width="130">
          <template #default="{ row }">
            <el-link :href="`https://steamcommunity.com/sharedfiles/filedetails/?id=${row.id}`" target="_blank"
              type="primary">{{ row.id }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="名称" min-width="200">
          <template #default="{ row }">
            <div>{{ row.title }}</div>
            <div class="desc">{{ row.description }}</div>
          </template>
        </el-table-column>
        <el-table-column label="订阅" width="90">
          <template #default="{ row }">{{ row.subscriptions ?? '-' }}</template>
        </el-table-column>
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ row.fileSize ? (row.fileSize / 1024 / 1024).toFixed(1) + ' MB' : '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button size="small" type="primary" :disabled="downloading || !instanceId"
              @click="download(row)">下载</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- mod 配置抽屉 -->
    <el-drawer v-model="configVisible" :title="`配置 mod ${configModId}`" size="480px" destroy-on-close>
      <div v-loading="configLoading">
        <el-alert type="info" :closable="false" class="mb"
          title="保存将整体替换该 mod 的 configuration_options（未在此列出的既有键会被清除），并确保该 mod 启用。" />
        <div v-if="!configStructure.length">该 mod 没有可配置项（configuration_options 为空）</div>
        <div v-for="opt in configStructure" :key="opt.name" class="config-row">
          <div class="config-label">
            <span>{{ opt.label || opt.name }}</span>
            <span v-if="opt.hover" class="desc">{{ opt.hover }}</span>
          </div>
          <el-select v-if="opt.options?.length" v-model="configValues[opt.name]" style="width: 100%"
            :placeholder="`默认：${defaultText(opt)}`">
            <el-option v-for="o in opt.options" :key="String(o.data)" :label="o.description" :value="o.data" />
          </el-select>
          <el-switch v-else-if="typeof opt.defaultValue === 'boolean'" v-model="configValues[opt.name]" />
          <el-input-number v-else-if="typeof opt.defaultValue === 'number'" v-model="configValues[opt.name]"
            style="width: 100%" />
          <el-input v-else v-model="configValues[opt.name]" :placeholder="defaultText(opt)" />
        </div>
        <el-button type="primary" :loading="configSaving" style="width: 100%; margin-top: 12px" @click="saveConfig">
          保存配置
        </el-button>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import {
  getModConfigStructure, getModDownloadTask, listMods, saveModConfigValue, saveMods,
  searchWorkshop, submitModDownload, queryWorkshop, type ModEntry, type TaskVO,
  type WorkshopItem, type ConfigurationOption
} from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const shard = ref<'master' | 'caves'>('master')
const mods = ref<ModEntry[]>([])
const selected = ref<ModEntry[]>([])
const newModId = ref('')
const loading = ref(false)
const saving = ref(false)

const selectedKeys = computed(() => selected.value.map(m => m.key))

function workshopIdOf(row: any): string | null {
  return row?.key?.startsWith('workshop-') ? row.key.substring('workshop-'.length) : null
}

async function load() {
  if (!instanceId.value) return
  loading.value = true
  try {
    mods.value = await listMods(instanceId.value, shard.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

function addMod() {
  const id = newModId.value.trim()
  if (!/^\d+$/.test(id)) {
    ElMessage.warning('请输入数字工坊 ID')
    return
  }
  const key = 'workshop-' + id
  if (mods.value.some(m => m.key === key)) {
    ElMessage.warning('已存在')
    return
  }
  const entry: ModEntry = { key, enabled: true, configurationOptions: {}, title: null }
  mods.value.push(entry)
  newModId.value = ''
  // 懒查询标题
  queryWorkshop(id).then(titles => { entry.title = titles[id] ?? null }).catch(() => {})
}

function removeAt(index: number) {
  mods.value.splice(index, 1)
}

function removeSelected() {
  const keys = new Set(selectedKeys.value)
  mods.value = mods.value.filter(m => !keys.has(m.key))
  selected.value = []
}

async function save() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  saving.value = true
  try {
    await saveMods(instanceId.value, shard.value, mods.value)
    ElMessage.success('已保存，重启分片后生效')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

// ========== 工坊搜索 / 下载 ==========

const searchVisible = ref(false)
const searchText = ref('')
const searching = ref(false)
const searchError = ref('')
const searchRows = ref<WorkshopItem[]>([])

async function doSearch() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  searching.value = true
  searchError.value = ''
  try {
    const text = searchText.value.trim()
    if (/^\d+$/.test(text)) {
      // 纯数字按 ID 查详情
      const titles = await queryWorkshop(text)
      searchRows.value = [{ id: text, title: titles[text] ?? null, previewUrl: null, fileSize: null, subscriptions: null, description: null }]
    } else {
      const data = await searchWorkshop(instanceId.value, text)
      searchRows.value = data.rows ?? []
      if (!searchRows.value.length) ElMessage.info('无搜索结果')
    }
  } catch (e: any) {
    searchError.value = e?.message ?? '搜索失败'
  } finally {
    searching.value = false
  }
}

const downloading = ref(false)
const activeTask = ref<TaskVO | null>(null)
const activeModId = ref('')
let pollTimer: ReturnType<typeof setInterval> | null = null

const downloadStatus = computed(() => {
  const s = activeTask.value?.status
  if (s === 'FAILED') return 'exception'
  if (s === 'COMPLETED') return 'success'
  return undefined
})
const downloadStatusText = computed(() => {
  const s = activeTask.value?.status
  if (s === 'FAILED') return '下载失败'
  if (s === 'COMPLETED') return '下载完成'
  return '等待任务中心调度...'
})

async function download(item: any) {
  if (!instanceId.value) return
  if (mods.value.some(m => m.key === 'workshop-' + item.id)) {
    ElMessage.info('该 mod 已在列表中')
  }
  downloading.value = true
  try {
    const taskId = await submitModDownload(instanceId.value, item.id)
    activeModId.value = item.id
    activeTask.value = { id: taskId, status: 'PENDING', progress: 0, result: null, resultSummary: null, errorMessage: null, progressMessage: null }
    startPolling(taskId)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交下载失败')
  } finally {
    downloading.value = false
  }
}

function startPolling(taskId: string) {
  stopPolling()
  pollTimer = setInterval(async () => {
    try {
      const task = await getModDownloadTask(taskId)
      activeTask.value = task
      if (task.status === 'COMPLETED') {
        stopPolling()
        ElMessage.success(`mod ${activeModId.value} 下载完成，添加后重启分片生效`)
        activeTask.value = null
        ensureEntry(activeModId.value)
      } else if (task.status === 'FAILED') {
        stopPolling()
        ElMessage.error(task.errorMessage ?? '下载失败')
        activeTask.value = null
      } else if (task.status === 'CANCELLED') {
        stopPolling()
        activeTask.value = null
      }
    } catch {
      // 轮询失败静默，下轮再试
    }
  }, 2000)
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

/** 下载完成后把 mod 以启用状态加入列表（需手动保存才写入文件） */
function ensureEntry(modId: string) {
  const key = 'workshop-' + modId
  if (mods.value.some(m => m.key === key)) return
  const entry: ModEntry = { key, enabled: true, configurationOptions: {}, title: null }
  mods.value.push(entry)
  queryWorkshop(modId).then(titles => { entry.title = titles[modId] ?? null }).catch(() => {})
}

// ========== mod 配置抽屉 ==========

const configVisible = ref(false)
const configLoading = ref(false)
const configSaving = ref(false)
const configModId = ref('')
const configEntry = ref<ModEntry | null>(null)
const configStructure = ref<ConfigurationOption[]>([])
const configValues = ref<Record<string, any>>({})

function defaultText(opt: ConfigurationOption): string {
  const d = opt.defaultValue
  if (d === undefined || d === null) return '未设置'
  if (typeof d === 'boolean') return d ? 'true' : 'false'
  return String(d)
}

async function openConfig(row: any) {
  const id = workshopIdOf(row)
  if (!id || !instanceId.value) return
  configModId.value = id
  configEntry.value = row
  configVisible.value = true
  configLoading.value = true
  try {
    configStructure.value = await getModConfigStructure(instanceId.value, shard.value, id)
    const existing = row.configurationOptions ?? {}
    const values: Record<string, any> = {}
    for (const opt of configStructure.value) {
      values[opt.name] = existing[opt.name] !== undefined ? existing[opt.name] : opt.defaultValue
    }
    configValues.value = values
  } catch (e: any) {
    ElMessage.error(e?.message ?? '读取配置结构失败')
    configVisible.value = false
  } finally {
    configLoading.value = false
  }
}

async function saveConfig() {
  if (!instanceId.value || !configEntry.value) return
  configSaving.value = true
  try {
    await saveModConfigValue(instanceId.value, shard.value, configModId.value, configValues.value)
    // 同步本地行（title/结构不变，值与启用态刷新）
    configEntry.value.configurationOptions = { ...configValues.value }
    configEntry.value.enabled = true
    configVisible.value = false
    ElMessage.success('配置已保存（modoverrides.lua 已重生成），重启分片后生效')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存配置失败')
  } finally {
    configSaving.value = false
  }
}

onMounted(load)
onBeforeUnmount(stopPolling)
watch([shard, instanceId], load)
</script>

<style lang="scss" scoped>
.dst-mods {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;

    .header-actions {
      display: flex;
      gap: 8px;
    }
  }

  .add-row {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 12px;
  }

  .download-status {
    display: flex;
    align-items: center;
    gap: 12px;

    .progress {
      flex: 1;
    }

    .msg {
      color: var(--el-text-color-secondary);
      font-size: 12px;
    }
  }

  .desc {
    color: var(--el-text-color-secondary);
    font-size: 12px;
    margin-left: 8px;
  }

  .config-row {
    margin-bottom: 16px;

    .config-label {
      display: flex;
      flex-direction: column;
      margin-bottom: 4px;
    }
  }
}
</style>
