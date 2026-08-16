<template>
  <div class="dst-settings">
    <el-alert type="info" :closable="false" class="mb"
      title="配置直接写入实例目录的游戏文件（cluster.ini / server.ini / cluster_token.txt / leveldataoverride.lua），文件中未在表单出现的节与键会原样保留。部分配置需重启服务器后生效。" />

    <el-tabs v-model="activeTab">
      <!-- token -->
      <el-tab-pane label="服务器令牌" name="token">
        <el-card shadow="never">
          <div class="token-row">
            <el-tag :type="tokenState?.present ? 'success' : 'danger'">
              {{ tokenState?.present ? `已设置（${tokenState?.masked}）` : '未设置' }}
            </el-tag>
            <el-input v-model="tokenInput" placeholder="粘贴 Klei 服务器 token（https://accounts.klei.com/account/game/servers）" clearable show-password />
            <el-button type="primary" :loading="tokenSaving" @click="saveTokenAction">保存 token</el-button>
          </div>
          <div class="hint">多个实例需使用不同 Klei 账号的 token，否则会在 Klei 侧冲突。</div>
        </el-card>
      </el-tab-pane>

      <!-- cluster.ini -->
      <el-tab-pane label="集群设置（cluster.ini）" name="cluster">
        <IniEditor ref="clusterEditor" :instance-id="instanceId" file="cluster" @saved="onSaved" />
      </el-tab-pane>

      <!-- server.ini -->
      <el-tab-pane label="分片设置（server.ini）" name="server">
        <el-tabs v-model="serverShard" tab-position="left">
          <el-tab-pane label="地面 Master" name="master">
            <IniEditor ref="masterEditor" :instance-id="instanceId" file="master" @saved="onSaved" />
          </el-tab-pane>
          <el-tab-pane label="洞穴 Caves" name="caves">
            <IniEditor ref="cavesEditor" :instance-id="instanceId" file="caves" @saved="onSaved" />
          </el-tab-pane>
        </el-tabs>
      </el-tab-pane>

      <!-- world gen -->
      <el-tab-pane label="世界生成" name="world">
        <el-tabs v-model="worldShard" tab-position="left">
          <el-tab-pane label="地面 Master" name="master">
            <WorldGenEditor :instance-id="instanceId" shard="master" />
          </el-tab-pane>
          <el-tab-pane label="洞穴 Caves" name="caves">
            <WorldGenEditor :instance-id="instanceId" shard="caves" />
          </el-tab-pane>
        </el-tabs>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { usePluginStore } from '@/stores/plugin'
import { getTokenState, saveToken, type IniSections } from '@/api/dst'
import IniEditor from '@/components/IniEditor.vue'
import WorldGenEditor from '@/components/WorldGenEditor.vue'

const pluginStore = usePluginStore()
const instanceId = computed(() => pluginStore.instanceInfo?.instanceId ?? null)

const activeTab = ref('token')
const serverShard = ref('master')
const worldShard = ref('master')

const tokenState = ref<{ present: boolean; masked: string } | null>(null)
const tokenInput = ref('')
const tokenSaving = ref(false)

const clusterEditor = ref<InstanceType<typeof IniEditor> | null>(null)
const masterEditor = ref<InstanceType<typeof IniEditor> | null>(null)
const cavesEditor = ref<InstanceType<typeof IniEditor> | null>(null)

async function refreshToken() {
  if (!instanceId.value) return
  try {
    tokenState.value = await getTokenState(instanceId.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '获取 token 状态失败')
  }
}

async function saveTokenAction() {
  if (!instanceId.value) {
    ElMessage.warning('未获取到实例信息')
    return
  }
  if (!tokenInput.value.trim()) {
    ElMessage.warning('请输入 token')
    return
  }
  tokenSaving.value = true
  try {
    await saveToken(instanceId.value, tokenInput.value.trim())
    ElMessage.success('token 已保存')
    tokenInput.value = ''
    await refreshToken()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    tokenSaving.value = false
  }
}

function onSaved(_sections: IniSections) {
  ElMessage.success('配置已保存')
}

onMounted(() => {
  refreshToken()
})
</script>

<style lang="scss" scoped>
.dst-settings {
  padding: 16px;

  .mb {
    margin-bottom: 16px;
  }

  .token-row {
    display: flex;
    align-items: center;
    gap: 8px;

    .el-input {
      flex: 1;
    }
  }

  .hint {
    margin-top: 8px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
}
</style>
