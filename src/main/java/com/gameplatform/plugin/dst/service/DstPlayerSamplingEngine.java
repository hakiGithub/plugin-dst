package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.extension.PlayerSampleResource;
import com.gameplatform.plugin.dst.extension.PlayerSampleSpec;
import com.gameplatform.plugin.dst.extension.SamplingConfigResource;
import com.gameplatform.plugin.dst.extension.SamplingConfigSpec;
import com.gameplatform.plugin.dst.extension.UidMapResource;
import com.gameplatform.plugin.dst.extension.UidMapSpec;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.dst.util.OnlinePlayerLogParser;
import com.gameplatform.plugin.extension.ExtensionClient;
import com.gameplatform.plugin.extension.ListOptions;

import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.vo.InstanceVO;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 玩家采样引擎（ADR-0006/0008 决策 2）：内部 fixed-delay 心跳（不进平台计划，
 * 避免刷运行历史），周期注入带锚点的 GetClientTable Lua 并解析 server_log，
 * 快照落 ExtensionClient（30 天保留可配），同时喂 DstIdleTracker 与 uid 映射。
 *
 * <p>采样间隔即甘特图粒度（区间 [ts, ts+interval)）；改频率影响历史数据语义（同 DMP）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstPlayerSamplingEngine {

    /** 无有效在线数据（查询失败/无新鲜采样）约定值 */
    public static final int ONLINE_COUNT_UNKNOWN = -1;
    /** 采样新鲜度：最新样本超过 2 个间隔视为过期 */
    private static final long STALE_FACTOR = 2;
    /** 回读日志轮询节奏（对齐控制台查询任务） */
    private static final long POLL_INTERVAL_MS = DstConstants.QUERY_POLL_INTERVAL_MS;
    private static final long POLL_TIMEOUT_MS = DstConstants.QUERY_TOTAL_TIMEOUT_MS;

    private final ExtensionClient extensionClient;
    private final InstanceQueryService instanceQueryService;
    private final DstInstanceSupport instanceSupport;
    private final DstConsoleService consoleService;
    private final DstIdleTracker idleTracker;

    private java.util.concurrent.ScheduledExecutorService scheduler;
    private volatile long lastCycleAt = 0;

    @PostConstruct
    public void start() {
        scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dst-player-sampling");
            t.setDaemon(true);
            return t;
        });
        // 每分钟心跳一次，到间隔才真正采样——间隔变更无需重建调度
        scheduler.scheduleWithFixedDelay(this::tick, 1, 1, java.util.concurrent.TimeUnit.MINUTES);
        log.info("[DST] 玩家采样引擎已启动");
    }

    @PreDestroy
    public void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    private void tick() {
        try {
            SamplingConfigSpec config = getConfig();
            long intervalMs = config.getIntervalMinutes() * 60_000L;
            if (lastCycleAt != 0 && System.currentTimeMillis() - lastCycleAt < intervalMs) {
                return;
            }
            lastCycleAt = System.currentTimeMillis();
            runCycle(config);
        } catch (Exception e) {
            log.error("[DST] 玩家采样周期异常", e);
        }
    }

    /** 采样一轮：遍历全部 dst 实例（单实例失败跳过不影响其他） */
    void runCycle(SamplingConfigSpec config) {
        List<InstanceVO> instances;
        try {
            instances = instanceQueryService.listByGameCode("dst");
        } catch (Exception e) {
            log.warn("[DST] 拉取 dst 实例列表失败: {}", e.getMessage());
            return;
        }
        if (instances == null) {
            return;
        }
        long ts = System.currentTimeMillis();
        for (InstanceVO vo : instances) {
            try {
                sampleInstance(vo.getId(), ts);
            } catch (Exception e) {
                log.debug("[DST] 实例采样失败（跳过）: instanceId={}, {}", vo.getId(), e.getMessage());
            }
        }
        trimExpired(config);
    }

    /** 单实例采样：运行态预检（停机实例跳过——等同 onInstanceStop 暂停采样的等效实现，
     * GameEnhancementExtension 生命周期回调无法注入子容器 Bean）→ 注入 → 回读 → 落库 */
    void sampleInstance(Long instanceId, long ts) throws Exception {
        DstEnv env = instanceSupport.resolveEnv(instanceId);
        if (!isRunning(instanceId)) {
            log.debug("[DST] 实例未运行，跳过采样: instanceId={}", instanceId);
            return;
        }
        List<OnlinePlayerLogParser.PlayerEntry> players = queryOnlinePlayers(env);

        PlayerSampleSpec spec = new PlayerSampleSpec();
        spec.setTs(ts);
        spec.setPlayers(new ArrayList<>());
        for (OnlinePlayerLogParser.PlayerEntry p : players) {
            PlayerSampleSpec.PlayerEntry entry = new PlayerSampleSpec.PlayerEntry();
            entry.setUid(p.uid);
            entry.setNickname(p.nickname);
            entry.setPrefab(p.prefab);
            spec.getPlayers().add(entry);
        }
        PlayerSampleResource resource = new PlayerSampleResource();
        resource.setName(instanceId + "-" + ts);
        resource.setSpec(spec);
        extensionClient.create(resource);

        boolean playersOnline = !players.isEmpty();
        idleTracker.record(instanceId, playersOnline, config().getIntervalMinutes() * 60L);
        if (playersOnline) {
            upsertUids(instanceId, players, ts);
        }
        log.debug("[DST] 采样完成: instanceId={}, online={}", instanceId, players.size());
    }

    /**
     * 注入带锚点的 Lua 并回读解析（复用控制台查询通道模式，tmux send-keys）。
     */
    List<OnlinePlayerLogParser.PlayerEntry> queryOnlinePlayers(DstEnv env) throws InterruptedException {
        consoleService.sendCommand(env.instanceId(), OnlinePlayerLogParser.CLIENT_TABLE_LUA);
        long deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_INTERVAL_MS);
            String tail = consoleService.tailServerLog(env, DstConstants.SHARD_MASTER, 80);
            if (tail.contains("playerlist 99999999")) {
                return OnlinePlayerLogParser.parse(tail);
            }
        }
        log.debug("[DST] 采样未捕获输出: instanceId={}", env.instanceId());
        return List.of();
    }

    private void upsertUids(Long instanceId, List<OnlinePlayerLogParser.PlayerEntry> players, long ts) {
        for (OnlinePlayerLogParser.PlayerEntry p : players) {
            try {
                String name = p.uid + ":" + instanceId;
                Optional<UidMapResource> existing = extensionClient.listAll(UidMapResource.class).stream()
                        .filter(r -> name.equals(r.getName()))
                        .findFirst();
                UidMapResource resource = existing.orElseGet(() -> {
                    UidMapResource r = new UidMapResource();
                    r.setName(name);
                    UidMapSpec s = new UidMapSpec();
                    s.setUid(p.uid);
                    s.setInstanceId(instanceId);
                    r.setSpec(s);
                    return r;
                });
                resource.getSpec().setNickname(p.nickname);
                resource.getSpec().setLastSeen(ts);
                if (existing.isPresent()) {
                    extensionClient.update(resource);
                } else {
                    extensionClient.create(resource);
                }
            } catch (Exception e) {
                log.debug("[DST] uid 映射写入失败: uid={}, {}", p.uid, e.getMessage());
            }
        }
    }

    // ========== 查询支持（InstanceInfoProvider / 智能更新 / 查询 API） ==========

    /**
     * 即时刷新在线人数（InstanceInfoProvider 采样过期时的补采通道；
     * in-flight 门闸防并发重复注入，主应用 3s 预算内完不成则调用方拿 -1 降级）。
     */
    public int refreshOnlineCount(Long instanceId) {
        if (!refreshInFlight.compareAndSet(false, true)) {
            return ONLINE_COUNT_UNKNOWN;
        }
        try {
            if (!isRunning(instanceId)) {
                return 0;
            }
            sampleInstance(instanceId, System.currentTimeMillis());
            return latestOnlineCount(instanceId);
        } catch (Exception e) {
            log.debug("[DST] 即时采样失败: instanceId={}, {}", instanceId, e.getMessage());
            return ONLINE_COUNT_UNKNOWN;
        } finally {
            refreshInFlight.set(false);
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean refreshInFlight =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** runStatus == 1（RUNNING）判定；状态值属 R2 实测项 */
    private boolean isRunning(Long instanceId) {
        InstanceVO vo = instanceQueryService.getInstanceById(instanceId);
        return vo != null && "1".equals(String.valueOf(vo.getRunStatus()));
    }

    /**
     * 最新采样在线人数。
     *
     * @return 人数；采样缺失或已过期（超过 2 个间隔）返回 {@link #ONLINE_COUNT_UNKNOWN}
     */
    public int latestOnlineCount(Long instanceId) {
        PlayerSampleSpec sample = latestSample(instanceId);
        if (sample == null) {
            return ONLINE_COUNT_UNKNOWN;
        }
        long staleMs = STALE_FACTOR * getConfig().getIntervalMinutes() * 60_000L;
        if (System.currentTimeMillis() - sample.getTs() > staleMs) {
            return ONLINE_COUNT_UNKNOWN;
        }
        return sample.getPlayers() == null ? 0 : sample.getPlayers().size();
    }

    /** 最新采样（无则 null） */
    public PlayerSampleSpec latestSample(Long instanceId) {
        return listSamples(instanceId, 0, 1).stream().findFirst().orElse(null);
    }

    /**
     * 实例采样列表（按时间倒序）。ts 下推到 specFilter（json_extract），避免全表内存过滤
     * （ADR-0006 后果条款）；orderBy 语义平台未定型，仅做内存排序。
     */
    public List<PlayerSampleSpec> listSamples(Long instanceId, long fromTs, int limit) {
        String prefix = instanceId + "-";
        List<PlayerSampleResource> resources;
        if (fromTs > 0) {
            resources = extensionClient.list(PlayerSampleResource.class, ListOptions.builder()
                    .specFilter("$.ts", ">", fromTs)
                    .limit(Math.max(limit, 1))
                    .build());
        } else {
            resources = extensionClient.listAll(PlayerSampleResource.class);
        }
        List<PlayerSampleSpec> samples = new ArrayList<>();
        for (PlayerSampleResource r : resources) {
            if (!r.getName().startsWith(prefix) || r.getSpec() == null) {
                continue;
            }
            samples.add(r.getSpec());
        }
        samples.sort((a, b) -> Long.compare(b.getTs(), a.getTs()));
        return samples.size() > limit ? new ArrayList<>(samples.subList(0, limit)) : samples;
    }

    /** 保留窗口（毫秒） */
    public long retentionMs() {
        return Duration.ofDays(getConfig().getRetentionDays()).toMillis();
    }

    // ========== 配置 ==========

    public SamplingConfigSpec getConfig() {
        Optional<SamplingConfigResource> existing = extensionClient.listAll(SamplingConfigResource.class).stream()
                .filter(r -> "sampling-config".equals(r.getName()))
                .findFirst();
        if (existing.isPresent()) {
            return existing.get().getSpec();
        }
        return new SamplingConfigSpec();
    }

    public SamplingConfigSpec saveConfig(SamplingConfigSpec update) {
        if (update.getIntervalMinutes() == null || update.getIntervalMinutes() < 1 || update.getIntervalMinutes() > 60) {
            throw new IllegalArgumentException("intervalMinutes 取值 1-60");
        }
        if (update.getRetentionDays() == null || update.getRetentionDays() < 1 || update.getRetentionDays() > 365) {
            throw new IllegalArgumentException("retentionDays 取值 1-365");
        }
        Optional<SamplingConfigResource> existing = extensionClient.listAll(SamplingConfigResource.class).stream()
                .filter(r -> "sampling-config".equals(r.getName()))
                .findFirst();
        if (existing.isPresent()) {
            SamplingConfigResource resource = existing.get();
            resource.setSpec(update);
            extensionClient.update(resource);
        } else {
            SamplingConfigResource resource = new SamplingConfigResource();
            resource.setName("sampling-config");
            resource.setSpec(update);
            extensionClient.create(resource);
        }
        log.info("[DST] 采样配置已保存: interval={}min, retention={}d",
                update.getIntervalMinutes(), update.getRetentionDays());
        return update;
    }

    /** 实例删除后的采样/uid 数据清理（自清理机制调用） */
    public void cleanupInstance(Long instanceId) {
        String prefix = instanceId + "-";
        for (PlayerSampleResource r : extensionClient.listAll(PlayerSampleResource.class)) {
            if (r.getName().startsWith(prefix)) {
                try {
                    extensionClient.deleteById(PlayerSampleResource.class, r.getId());
                } catch (Exception e) {
                    log.debug("[DST] 清理采样记录失败: {}", e.getMessage());
                }
            }
        }
        for (UidMapResource r : extensionClient.listAll(UidMapResource.class)) {
            if (r.getSpec() != null && instanceId.equals(r.getSpec().getInstanceId())) {
                try {
                    extensionClient.deleteById(UidMapResource.class, r.getId());
                } catch (Exception e) {
                    log.debug("[DST] 清理 uid 映射失败: {}", e.getMessage());
                }
            }
        }
        idleTracker.reset(instanceId);
    }

    private void trimExpired(SamplingConfigSpec config) {
        long cutoff = Instant.now().toEpochMilli() - Duration.ofDays(config.getRetentionDays()).toMillis();
        for (PlayerSampleResource r : extensionClient.listAll(PlayerSampleResource.class)) {
            if (r.getSpec() != null && r.getSpec().getTs() < cutoff) {
                try {
                    extensionClient.deleteById(PlayerSampleResource.class, r.getId());
                } catch (Exception e) {
                    log.debug("[DST] 过期采样清理失败: {}", e.getMessage());
                }
            }
        }
    }

    private SamplingConfigSpec config() {
        return getConfig();
    }
}
