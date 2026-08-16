/**
 * Wujie 微前端环境下的 window 扩展类型声明。
 */
declare interface Window {
  __POWERED_BY_WUJIE__?: boolean
  __WUJIE_MOUNT?: () => void
  __WUJIE_UNMOUNT?: () => void
  $wujie?: {
    props?: Record<string, any>
    bus?: Record<string, any>
  }
}
