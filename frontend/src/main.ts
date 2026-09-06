/**
 * 入口
 *
 * 关键点：
 *   - 导出 Wujie 生命周期（bootstrap / mount / unmount），主应用通过 Wujie 加载子应用
 *   - 兼容旧版 window.__WUJIE_MOUNT 挂载方式
 *   - Vite 开发模式（dev）下直接渲染
 *   - 挂载容器：Wujie 通过 props.container 传入，dev 模式使用 #app
 *   - smart-update/04：Wujie 模式初始化 SDK（事件订阅 + READY 握手）+ 双向路由联动
 */
import { createApp, type App as VueApp } from 'vue'
import type { Router } from 'vue-router'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import './styles/index.scss'

// Night Operations 暗色单主题（ADR-0007）：与宿主主应用保持一致，无明暗切换
document.documentElement.classList.add('dark')

import App from './App.vue'
import { createPluginRouter } from './router'
import { usePluginStore } from './stores/plugin'
import { detectMode } from './utils/runtime'

let app: VueApp<Element> | null = null
// 插件 store 实例，用于 Wujie 卸载时清理
let pluginStore: ReturnType<typeof usePluginStore> | null = null
// 路由联动清理器（Wujie 卸载时解绑 bus 监听）
let detachRouteSync: (() => void) | null = null

/**
 * 挂接主应用 ⇄ 子应用双向路由联动：
 * - 宿主 NAVIGATE_TO 下发 → 子应用内部 router.push（切页不重挂载子应用）
 * - 子应用路由变化 afterEach → ROUTE_CHANGE 上报宿主（同步 URL 与侧边栏高亮）
 */
function attachRouteSync(router: Router, store: ReturnType<typeof usePluginStore>): void {
  const wujie = (window as any).$wujie
  const bus = wujie?.bus
  const sdk = store.sdk
  if (!bus || !sdk) {
    return
  }

  const onNavigateTo = (payload: any) => {
    const path = typeof payload === 'string' ? payload : payload?.path
    if (typeof path === 'string' && path.startsWith('/')) {
      router.push(path).catch(() => {
        // 忽略重复导航
      })
    }
  }
  const navigateEvent = sdk.getEventName('NAVIGATE_TO')
  bus.$on(navigateEvent, onNavigateTo)

  const removeAfterEach = router.afterEach(to => {
    bus.$emit(sdk.getEventName('ROUTE_CHANGE'), { path: to.path })
  })

  detachRouteSync = () => {
    bus.$off(navigateEvent, onNavigateTo)
    removeAfterEach()
  }
}

function render(props: Record<string, any> = {}): void {
  if (app) {
    destroyApp()
  }

  app = createApp(App)

  // 注册所有 Element Plus 图标
  for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
    app.component(key, component)
  }

  const pinia = createPinia()
  app.use(pinia)

  // 初始化 store；Wujie 模式先起 SDK 再同步 props（detectMode 读 window.__POWERED_BY_WUJIE__）
  pluginStore = usePluginStore()
  const mode = detectMode(props)
  if (mode === 'wujie') {
    pluginStore.initSDK()
    if (window.$wujie?.props) {
      pluginStore.syncFromWujieProps()
    }
  }

  const router = createPluginRouter(props)
  app.use(router)
  app.use(ElementPlus)

  // 决定挂载容器
  const container = props.container
    ? (typeof props.container === 'string'
        ? document.querySelector(props.container)
        : props.container)
    : document.getElementById('app')

  if (!container) {
    throw new Error('[DST] 找不到挂载容器')
  }

  // Wujie 模式挂接双向路由联动
  if (mode === 'wujie') {
    attachRouteSync(router, pluginStore)
  }

  app.mount(container)

  // READY 握手：告知宿主子应用已就绪
  if (mode === 'wujie') {
    pluginStore.ready()
  }
}

function destroyApp(): void {
  detachRouteSync?.()
  detachRouteSync = null
  pluginStore?.destroySDK()
  pluginStore = null
  app?.unmount()
  app = null
}

// Wujie 生命周期
const bootstrap = async (): Promise<void> => {
  console.log('[DST] Wujie bootstrap')
}

const mount = async (props: Record<string, any> = {}): Promise<void> => {
  render(props)
}

const unmount = async (): Promise<void> => {
  destroyApp()
}

export { bootstrap, mount, unmount }

// 兼容旧版 Wujie 的 window 挂载方式
if (window.__POWERED_BY_WUJIE__) {
  window.__WUJIE_MOUNT = () => mount(window.$wujie?.props || {})
  window.__WUJIE_UNMOUNT = () => unmount()
} else {
  // Vite 开发模式直接挂载
  render()
}
