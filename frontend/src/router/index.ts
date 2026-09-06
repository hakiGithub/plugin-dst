/**
 * 路由配置
 *
 * 关键约束（ADR-0001）：
 *   - 路由 path 必须与后端 DstExtension.getMenus() 声明的 path 严格对齐
 *     （/console、/settings），否则点击主应用侧边栏菜单时会白屏
 *
 * 两种 history 模式（ADR-0003 起 standalone 模式已废弃）：
 *   - wujie: createWebHashHistory()   hash 路由，避免与主应用 history 冲突
 *   - dev:   createWebHistory('/')    Vite 开发模式
 */
import { createRouter, createWebHistory, createWebHashHistory } from 'vue-router'
import type { RouteRecordRaw, Router } from 'vue-router'

export const routes: RouteRecordRaw[] = [
  {
    path: '/',
    redirect: '/console'
  },
  {
    path: '/console',
    name: 'Console',
    component: () => import('@/pages/Console.vue'),
    meta: { title: '服务器控制台', icon: 'Monitor' }
  },
  {
    path: '/settings',
    name: 'Settings',
    component: () => import('@/pages/Settings.vue'),
    meta: { title: '房间设置', icon: 'Setting' }
  },
  {
    path: '/players',
    name: 'Players',
    component: () => import('@/pages/Players.vue'),
    meta: { title: '玩家管理', icon: 'User' }
  },
  {
    path: '/player-stats',
    name: 'PlayerStats',
    component: () => import('@/pages/PlayerStats.vue'),
    meta: { title: '玩家统计', icon: 'DataLine' }
  },
  {
    path: '/mods',
    name: 'Mods',
    component: () => import('@/pages/Mods.vue'),
    meta: { title: 'Mod 管理', icon: 'Box' }
  },
  {
    path: '/backup',
    name: 'Backup',
    component: () => import('@/pages/Backup.vue'),
    meta: { title: '备份管理', icon: 'FolderOpened' }
  },
  {
    path: '/schedules',
    name: 'Schedules',
    component: () => import('@/pages/Schedules.vue'),
    meta: { title: '定时任务', icon: 'Timer' }
  }
]

export function createPluginRouter(props: Record<string, any> = {}): Router {
  const isWujie = typeof window !== 'undefined' && Boolean(window.__POWERED_BY_WUJIE__)

  const history = isWujie
    ? createWebHashHistory()
    : createWebHistory('/')

  const router = createRouter({ history, routes })

  // 主应用通过 props.route 指定初始路由（如点击菜单跳转）
  const initialRoute = props?.route
  if (initialRoute && initialRoute !== '/') {
    router.replace(initialRoute).catch(() => { /* ignore duplicate nav */ })
  }

  return router
}

const router = createPluginRouter()
export default router
