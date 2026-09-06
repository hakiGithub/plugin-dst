package com.gameplatform.plugin.dst.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 实例无人秒数追踪（自动重置 idle 模式的数据源）。
 *
 * <p>当前为内存态接缝：玩家域采样引擎（player-domain/01，待实施）落地后
 * 由其采样节拍调用 {@link #record} 喂数据；在此之前 idle 模式读到的是 0
 * （即从未满足空闲条件，天然安全）。插件重启清零，与 DMP 内存态行为一致。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstIdleTracker {

    private final Map<Long, Long> idleSeconds = new ConcurrentHashMap<>();

    /**
     * 采样节拍喂数据：有人清零，无人累加采样间隔。
     */
    public void record(Long instanceId, boolean playersOnline, long intervalSeconds) {
        if (playersOnline) {
            idleSeconds.remove(instanceId);
        } else {
            idleSeconds.merge(instanceId, intervalSeconds, Long::sum);
        }
    }

    public long getIdleSeconds(Long instanceId) {
        return idleSeconds.getOrDefault(instanceId, 0L);
    }

    public void reset(Long instanceId) {
        idleSeconds.remove(instanceId);
    }
}
