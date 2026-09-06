package com.gameplatform.plugin.dst.extension;

import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.extension.InstanceDynamicInfo;
import com.gameplatform.plugin.extension.InstanceInfoProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 向平台供给 DST 在线人数（ADR-0017）：数据源为玩家域采样引擎的最新快照
 * （主应用侧 15s TTL 缓存，插件不做二次缓存）。
 *
 * <p>无新鲜采样时返回 null（主应用降级默认值，不落库）；
 * 智能更新的实时查询通道不经过这里（避免每次触发控制台注入）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Component
@RequiredArgsConstructor
public class DstInstanceInfoProvider implements InstanceInfoProvider {

    private final DstPlayerSamplingEngine samplingEngine;

    @Override
    public InstanceDynamicInfo getInstanceInfo(long instanceId) {
        int count = samplingEngine.latestOnlineCount(instanceId);
        if (count >= 0) {
            return InstanceDynamicInfo.ofPlayerCount(count);
        }
        // 采样过期/缺失：即时补采一次（引擎内带 in-flight 门闸；主应用 3s 预算内
        // 未完成则拿到 -1 → null 降级，下一轮 TTL 再试）
        count = samplingEngine.refreshOnlineCount(instanceId);
        return count < 0 ? null : InstanceDynamicInfo.ofPlayerCount(count);
    }
}
