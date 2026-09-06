package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.vo.InstanceVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 从 InstanceVO 解析 DST 运行环境（主机、容器、集群路径、tmux 会话）。
 *
 * <p>容器名解析优先级对齐 LinuxGsmDockerAdapter.getContainerName：
 * configInfo.containerName → configInfo.runtimeMetadata.containerName，
 * 插件侧不再做 compose ps 兜底查询（适配器已保证 deploy 后两者至少其一存在）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Component
@RequiredArgsConstructor
public class DstInstanceSupport {

    private final com.gameplatform.plugin.service.InstanceQueryService instanceQueryService;

    /**
     * 解析后的 DST 实例运行环境。
     */
    public record DstEnv(Long instanceId, Long hostId, String containerName,
                         String clusterName, String tmuxSession, String containerUser) {
    }

    /** 实例不存在异常的消息前缀（跨类判定依赖此常量，勿改文案漂移） */
    public static final String INSTANCE_NOT_FOUND_PREFIX = "实例不存在: ";

    public InstanceVO getInstance(Long instanceId) {
        InstanceVO vo = instanceQueryService.getInstanceById(instanceId);
        if (vo == null) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    INSTANCE_NOT_FOUND_PREFIX + instanceId);
        }
        if (!"dst".equalsIgnoreCase(vo.getGameCode())) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "实例不属于 dst 游戏: " + vo.getGameCode());
        }
        return vo;
    }

    public DstEnv resolveEnv(Long instanceId) {
        InstanceVO vo = getInstance(instanceId);
        String containerName = resolveContainerName(vo);
        if (containerName == null || containerName.isBlank()) {
            throw new DstPluginException(DstPluginException.CONSOLE,
                    "无法解析实例容器名（实例可能尚未完成部署），instanceId=" + instanceId);
        }
        Map<String, Object> dstCfg = dstConfigSection(vo);
        String clusterName = configString(dstCfg, "clusterName", DstConstants.DEFAULT_CLUSTER_NAME);
        String tmuxSession = configString(dstCfg, "tmuxSession", DstConstants.DEFAULT_TMUX_SESSION);
        String containerUser = configString(dstCfg, "containerUser", DstConstants.DEFAULT_CONTAINER_USER);
        return new DstEnv(instanceId, vo.getHostId(), containerName, clusterName, tmuxSession, containerUser);
    }

    private String resolveContainerName(InstanceVO vo) {
        String name = configString(vo.getConfigInfo(), "containerName", null);
        if (name != null && !name.isBlank()) {
            return name;
        }
        Object runtimeMeta = vo.getConfigInfo() == null ? null : vo.getConfigInfo().get("runtimeMetadata");
        if (runtimeMeta instanceof Map<?, ?> meta) {
            Object saved = meta.get("containerName");
            if (saved != null && !saved.toString().isBlank()) {
                return saved.toString();
            }
        }
        if (vo.getRuntimeMetadata() != null) {
            Object saved = vo.getRuntimeMetadata().get("containerName");
            if (saved != null && !saved.toString().isBlank()) {
                return saved.toString();
            }
        }
        return null;
    }

    /**
     * 读取实例 configInfo 中插件配置段（dst.*）的字符串值
     * （公共入口，供其他服务复用解析逻辑，避免散落重复）。
     */
    public String dstConfigValue(InstanceVO vo, String key, String defaultValue) {
        return configString(dstConfigSection(vo), key, defaultValue);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> dstConfigSection(InstanceVO vo) {
        Map<String, Object> configInfo = vo.getConfigInfo();
        if (configInfo == null) {
            return Map.of();
        }
        Object section = configInfo.get(DstConstants.CONFIG_KEY);
        return section instanceof Map ? (Map<String, Object>) section : Map.of();
    }

    private String configString(Map<String, Object> config, String key, String defaultValue) {
        if (config == null) {
            return defaultValue;
        }
        Object value = config.get(key);
        return value == null || value.toString().isBlank() ? defaultValue : value.toString();
    }
}
