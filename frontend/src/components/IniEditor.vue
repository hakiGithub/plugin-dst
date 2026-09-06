<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <span>{{ fileLabel }} 节-键编辑（合并保存，未知项保留）</span>
        <div>
          <el-button size="small" @click="load">重新加载</el-button>
          <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
        </div>
      </div>
    </template>

    <el-collapse v-model="openSections">
      <el-collapse-item v-for="(keys, section) in sections" :key="section" :name="section">
        <template #title>
          <span class="section-title">{{ section || '（无节名键）' }}</span>
          <span v-if="sectionMetaOf(section)" class="section-desc">— {{ sectionMetaOf(section) }}</span>
        </template>
        <div class="kv-list">
          <div v-for="key in Object.keys(keys)" :key="key" class="kv-row">
            <div class="kv-key">
              <span class="kv-key-name">{{ key }}</span>
              <span v-if="metaOf(section, key)" class="kv-label">{{ metaOf(section, key)!.label }}</span>
            </div>
            <div class="kv-value">
              <el-input v-model="keys[key]" size="small" />
              <div v-if="metaOf(section, key)?.hint" class="kv-hint">{{ metaOf(section, key)!.hint }}</div>
            </div>
          </div>
          <div class="kv-add">
            <el-input v-model="newKey" size="small" placeholder="新键名" style="width: 200px" />
            <el-input v-model="newValue" size="small" placeholder="值" style="width: 200px" />
            <el-button size="small" @click="addKey(section)">新增键</el-button>
          </div>
        </div>
      </el-collapse-item>
    </el-collapse>
  </el-card>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { readIni, saveIni, type IniSections } from '@/api/dst'
import { lookupKeyMeta, lookupSectionMeta, type IniKeyMeta } from '@/components/iniKeyMeta'

const props = defineProps<{ instanceId: number | null; file: 'cluster' | 'master' | 'caves' }>()
const emit = defineEmits<{ (e: 'saved', sections: IniSections): void }>()

function metaOf(section: string, key: string): IniKeyMeta | undefined {
  return lookupKeyMeta(section, key)
}

function sectionMetaOf(section: string): string | undefined {
  return lookupSectionMeta(section)
}

const sections = ref<IniSections>({})
const openSections = ref<string[]>([])
const loading = ref(false)
const saving = ref(false)
const newKey = ref('')
const newValue = ref('')

const fileLabel = computed(() =>
  props.file === 'cluster' ? 'cluster.ini' : `server.ini（${props.file === 'master' ? '地面' : '洞穴'}）`)

async function load() {
  if (!props.instanceId) return
  loading.value = true
  try {
    sections.value = await readIni(props.instanceId, props.file)
    openSections.value = Object.keys(sections.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

function addKey(section: string) {
  const key = newKey.value.trim()
  if (!key) {
    ElMessage.warning('请输入键名')
    return
  }
  if (sections.value[section]?.[key] !== undefined) {
    ElMessage.warning('键已存在')
    return
  }
  sections.value[section][key] = newValue.value
  newKey.value = ''
  newValue.value = ''
}

async function save() {
  if (!props.instanceId) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  saving.value = true
  try {
    await saveIni(props.instanceId, props.file, sections.value)
    emit('saved', sections.value)
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
defineExpose({ load })
</script>

<style lang="scss" scoped>
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.section-title {
  font-family: monospace;
  font-weight: 600;
}

.section-desc {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.kv-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 10px;

  .kv-key {
    width: 260px;
    flex-shrink: 0;
    padding-top: 4px;

    .kv-key-name {
      font-family: monospace;
      font-size: 13px;
    }

    .kv-label {
      display: block;
      font-size: 12px;
      font-weight: 600;
      color: var(--el-text-color-regular);
    }
  }

  .kv-value {
    flex: 1;

    .kv-hint {
      margin-top: 2px;
      font-size: 12px;
      line-height: 1.5;
      color: var(--el-text-color-secondary);
    }
  }
}

.kv-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}
</style>
