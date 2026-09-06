<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header">
        <span>{{ title }}</span>
        <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
    </template>

    <div class="add-row">
      <el-input v-model="newId" :placeholder="addPlaceholder" style="width: 260px" clearable />
      <el-button size="small" @click="add">添加</el-button>
      <span class="hint">保存后新服生效；已在服玩家需重连</span>
    </div>

    <el-table :data="ids" size="small" max-height="400">
      <el-table-column label="#" type="index" width="50" />
      <el-table-column prop="" label="用户 ID">
        <template #default="{ row }">{{ row }}</template>
      </el-table-column>
      <el-table-column width="80" label="操作">
        <template #default="{ $index }">
          <el-button size="small" type="danger" link @click="removeAt($index)">移除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getPlayerList, savePlayerList } from '@/api/dst'

const props = defineProps<{
  instanceId: number | null
  type: 'admin' | 'block' | 'whitelist'
  title: string
  addPlaceholder: string
}>()

const ids = ref<any[]>([])
const newId = ref('')
const loading = ref(false)
const saving = ref(false)

async function load() {
  if (!props.instanceId) return
  loading.value = true
  try {
    ids.value = await getPlayerList(props.instanceId, props.type)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

function add() {
  const id = newId.value.trim()
  if (!id) {
    ElMessage.warning('请输入用户 ID')
    return
  }
  if (ids.value.includes(id)) {
    ElMessage.warning('已存在')
    return
  }
  ids.value.push(id)
  newId.value = ''
}

function removeAt(index: number) {
  ids.value.splice(index, 1)
}

async function save() {
  if (!props.instanceId) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  saving.value = true
  try {
    await savePlayerList(props.instanceId, props.type, ids.value)
    ElMessage.success('已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
watch(() => props.instanceId, load)
</script>

<style lang="scss" scoped>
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

  .hint {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
}
</style>
