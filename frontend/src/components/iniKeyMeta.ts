/**
 * DST 配置文件的键级中文说明（ADR-0003：仅作展示层元数据，
 * 不参与读写——文件仍是唯一事实源；未知键原样展示不翻译）。
 *
 * 说明内容标注了每个配置项对玩法/网络的实际影响。
 */
export interface IniKeyMeta {
  /** 中文名称 */
  label: string
  /** 作用与影响说明 */
  hint: string
}

/** 节名中文说明（section → 说明） */
export const iniSectionMeta: Record<string, string> = {
  GAMEPLAY: '玩法设置',
  NETWORK: '大厅与网络信息',
  MISC: '杂项设置',
  SHARD: '分片互联（地面与洞穴通信）',
  SERVER: '分片服务',
  STEAM: 'Steam 网络端口',
  ACCOUNT: '账号（编码相关）'
}

/**
 * 键级说明：section → key → meta。
 * 仅覆盖 DST 官方文档定义的常用键；未收录的键按未知键原样展示。
 */
export const iniKeyMeta: Record<string, Record<string, IniKeyMeta>> = {
  GAMEPLAY: {
    game_mode: {
      label: '游戏模式',
      hint: 'survival=生存（默认，可经试金石/复活门复活）、endless=永恒（死亡后在复活门无限重生）、wilderness=荒野（随机出生，死亡即断线重进）。决定核心玩法与死亡惩罚。'
    },
    max_players: {
      label: '最大玩家数',
      hint: '同时在线人数上限（不含服务器本身）。超过后新玩家无法加入；人数越多对带宽与 CPU 要求越高。'
    },
    pvp: {
      label: '玩家间伤害（PVP）',
      hint: 'true=玩家可以互相攻击；false=禁止玩家间伤害。影响合作或对抗玩法取向。'
    },
    pause_when_empty: {
      label: '空场暂停',
      hint: 'true=无人在线时世界时间暂停（季节推进、作物生长、资源刷新全部停止）。注意：开启后空场期间日志时间戳会停止，保活功能已用双信号规避误判。'
    },
    vote_kick_enabled: {
      label: '投票踢人',
      hint: 'true=允许玩家投票将他人踢出服务器。'
    }
  },
  NETWORK: {
    cluster_name: {
      label: '服务器名称',
      hint: '在大厅浏览列表中展示的服务器名。留空可能导致服务器不上列表。'
    },
    cluster_description: {
      label: '服务器描述',
      hint: '大厅列表中显示的简介文字。'
    },
    cluster_intention: {
      label: '游戏意图',
      hint: '仅作大厅列表筛选标签：cooperative=合作、competitive=竞争、social=社交、chaos=混乱。不影响实际玩法。'
    },
    cluster_language: {
      label: '语言标记',
      hint: 'zh / en 等。影响玩家在大厅按语言筛选时能否找到本服。'
    },
    cluster_password: {
      label: '进服密码',
      hint: '留空=任何人可加入；设置后玩家进服需输入密码。'
    },
    cluster_preferences: {
      label: '偏好标记',
      hint: '附加的列表筛选标记（逗号分隔），不影响玩法。'
    }
  },
  MISC: {
    console_enabled: {
      label: '控制台开关',
      hint: 'true=启用服务器控制台。本插件的命令注入走进程 stdin，此键必须保持 true，否则所有控制台/广播/查询功能失效。'
    },
    max_snapshots: {
      label: '回档快照数',
      hint: '游戏自动保存时保留的回档点数量，超出后滚动删除最旧。可在「备份管理 → 回档快照」查看与删除。'
    },
    autosaver_enabled: {
      label: '自动保存',
      hint: 'true=游戏周期性自动写存档。关闭后只有手动 c_save/关服才会落盘，断电丢进度风险高。'
    },
    tick_rate: {
      label: '模拟帧率',
      hint: '服务器模拟tick率（默认 15）。调高更流畅但 CPU 占用线性上升，一般保持默认。'
    }
  },
  SHARD: {
    shard_enabled: {
      label: '多分片开关',
      hint: 'true=启用分片系统。要开洞穴（Caves）必须为 true；纯地面单分片服可 false。'
    },
    bind_ip: {
      label: '通信绑定 IP',
      hint: '分片间通信的监听地址。地面与洞穴在同一容器内，保持 127.0.0.1 即可，不要改成 0.0.0.0 对外暴露。'
    },
    master_ip: {
      label: '主分片 IP',
      hint: '洞穴分片连接地面分片使用的地址。同容器内填 127.0.0.1。'
    },
    master_port: {
      label: '主分片通信端口',
      hint: '分片间通信 UDP 端口，两分片配置必须一致且互达；改错会导致洞穴连不上地面。'
    },
    cluster_key: {
      label: '分片互联密钥',
      hint: '地面与洞穴必须填同一个值，否则两个分片无法互认（表现为洞穴反复重连/进入洞穴后无人互通）。'
    }
  },
  SERVER: {
    name: {
      label: '分片名称',
      hint: '分片在集群内的显示名，一般 Master / Caves；与分片目录名保持一致。'
    },
    description: {
      label: '分片描述',
      hint: '分片级描述文字（大厅信息以 cluster.ini 的 cluster_description 为主）。'
    },
    port: {
      label: '游戏端口（UDP）',
      hint: '客户端连接的 UDP 端口。对外开服需在防火墙/端口映射放行；两分片不能相同。'
    },
    backup_count: {
      label: '分片备份计数',
      hint: '该分片保留的自动存档代数。'
    }
  },
  STEAM: {
    authentication_port: {
      label: 'Steam 鉴权端口（UDP）',
      hint: 'Steam 票据验证端口，对外开服需放行；两分片不能相同。'
    },
    master_port: {
      label: 'Steam 主端口（UDP）',
      hint: 'Steam 网络主端口，对外开服需放行；两分片不能相同。'
    },
    group_id: {
      label: 'Steam 组 ID',
      hint: '设置后仅该 Steam 组成员可加入（配合 group_only 使用）。'
    },
    group_only: {
      label: '仅限 Steam 组',
      hint: 'true=只允许指定 Steam 组成员进服。'
    }
  },
  SHARD_COMMON: {
    is_master: {
      label: '是否主分片',
      hint: '地面分片必须 true，洞穴分片必须 false。填反会导致世界无法互联。'
    },
    name: {
      label: '分片名',
      hint: '必须与分片目录名一致（Master / Caves）。'
    },
    id: {
      label: '分片 ID',
      hint: '多分片时的唯一标识数字，集群内不重复即可。'
    }
  }
}

/**
 * 查键级说明：SHARD 节在 server.ini 中的 is_master/name/id 与
 * SHARD_COMMON 语义一致，做一次兜底合并查询。
 */
export function lookupKeyMeta(section: string, key: string): IniKeyMeta | undefined {
  return iniKeyMeta[section]?.[key] ?? (section === 'SHARD' ? iniKeyMeta.SHARD_COMMON?.[key] : undefined)
}

export function lookupSectionMeta(section: string): string | undefined {
  return iniSectionMeta[section]
}
