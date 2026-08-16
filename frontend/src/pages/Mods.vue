<template>
  <div class="dst-mods">
    <el-alert type="info" :closable="false" class="mb"
      title="保存后重生成 modoverrides.lua（确定性覆盖，Lua 表不做手改保留）。需重启对应分片生效；服务器还需在 cluster.ini 或启动参数中启用创意工坊下载。" />

    <el-tabs v-model="shard" tab-position="left">
      <el-tab-pane label="地面 Master" name="master" />
      <el-tab-pane label="洞穴 Caves" name="caves" />
    </el-tabs>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="header">
          <span>Mod 列表（{{ shard === 'master' ? '地面' : '洞穴' }}）</span>
          <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
        </div>
      </template>

      <div class="add-row">
        <el-input v-model="newModId" placeholder="创意工坊物品 ID（URL 里的数字，如 1909184218）" style="width: 320px" clearable />
        <el-button size="small" @click="addMod">添加</el-button>
      </div>

      <el-table :data="mods" size="small">
        <el-table-column label="工坊 ID" width="160">
          <template #default="{ row }">
            <el-link :href="`https://steamcommunity.com/sharedfiles/filedetails/?id=${row.workshopId}`"
              target="_blank" type="primary">{{ row.workshopId }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="名称">
          <template #default="{ row }">{{ row.title ?? '（未知，未查询到工坊信息）' }}</template>
        </el-table-column>
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" />
          </template>
        </el-table-column>
        <el-table-column width="80" label="操作">
          <template #default="{ $index }">
            <el-button size="small" type="danger" link @click="removeAt($index)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import { listMods, saveMods, type ModEntry } from '@/api/dst'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const shard = ref<'master' | 'caves'>('master')
const mods = ref<ModEntry[]>([])
const newModId = ref('')
const loading = ref(false)
const saving = ref(false)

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
  if (mods.value.some(m => m.workshopId === id)) {
    ElMessage.warning('已存在')
    return
  }
  const entry: ModEntry = { workshopId: id, enabled: true, title: null }
  mods.value.push(entry)
  newModId.value = ''
  // 懒查询标题
  import('@/api/dst').then(({ queryWorkshop }) =>
    queryWorkshop(id).then(titles => { entry.title = titles[id] ?? null }).catch(() => {}))
}

function removeAt(index: number) {
  mods.value.splice(index, 1)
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

onMounted(load)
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
  }

  .add-row {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 12px;
  }
}
</style>
