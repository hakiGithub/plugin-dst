<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <span>leveldataoverride.lua（{{ shard === 'master' ? '地面' : '洞穴' }}）</span>
        <div>
          <el-select v-model="presetKey" placeholder="套用预设" size="small" style="width: 180px">
            <el-option v-for="(lua, key) in presets" :key="key" :label="presetLabel(key)" :value="key" />
          </el-select>
          <el-button size="small" :disabled="!presetKey" @click="applyPreset">套用</el-button>
          <el-button size="small" @click="load">重新加载</el-button>
          <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
        </div>
      </div>
    </template>

    <el-input v-model="lua" type="textarea" :rows="16" spellcheck="false"
      placeholder="return { override_enabled = true, preset = ... }" />
    <div class="hint">保存后需重启对应分片，且仅在重新生成世界（删档或 c_regenerateworld）时生效。</div>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getWorldPresets, readWorldGen, saveWorldGen } from '@/api/dst'

const props = defineProps<{ instanceId: number | null; shard: 'master' | 'caves' }>()

const lua = ref('')
const presets = ref<Record<string, string>>({})
const presetKey = ref('')
const loading = ref(false)
const saving = ref(false)

function presetLabel(key: string) {
  return key === 'default' ? '默认（SURVIVAL_TOGETHER）' : key
}

async function load() {
  if (!props.instanceId) return
  loading.value = true
  try {
    lua.value = await readWorldGen(props.instanceId, props.shard)
    presets.value = await getWorldPresets(props.shard)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

function applyPreset() {
  const preset = presets.value[presetKey.value]
  if (preset) {
    lua.value = preset
    ElMessage.success('预设已填入，保存后生效')
  }
}

async function save() {
  if (!props.instanceId) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  if (!lua.value.trim()) {
    ElMessage.warning('内容不能为空')
    return
  }
  saving.value = true
  try {
    await saveWorldGen(props.instanceId, props.shard, lua.value)
    ElMessage.success('已保存')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style lang="scss" scoped>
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

:deep(.el-textarea__inner) {
  font-family: monospace;
  font-size: 13px;
}
</style>
