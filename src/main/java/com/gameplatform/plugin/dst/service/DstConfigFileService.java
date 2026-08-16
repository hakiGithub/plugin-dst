package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.util.IniFile;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * DST 集群配置文件读写（ADR-0003：实例目录的游戏文件为唯一事实源）。
 *
 * <p>覆盖文件：cluster.ini、cluster_token.txt、Master/Caves 的 server.ini
 * 与 leveldataoverride.lua。读写均经 InstanceFileService（相对 /data 数据卷根）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstConfigFileService {

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    // ========== cluster.ini / server.ini（通用节-键表单） ==========

    /**
     * 读取 INI 文件为节-键有序表。
     *
     * @param file cluster / master / caves
     */
    public Map<String, Map<String, String>> readIni(Long instanceId, String file) {
        String path = iniPath(resolveClusterName(instanceId), file);
        String content = readOrEmpty(instanceId, path);
        if (content.isBlank()) {
            return IniFile.parse(defaultIni(file)).asMap();
        }
        return IniFile.parse(content).asMap();
    }

    /**
     * 合并保存 INI 文件（未知节键保留）。
     */
    public void writeIni(Long instanceId, String file, Map<String, Map<String, String>> sections) {
        String path = iniPath(resolveClusterName(instanceId), file);
        String current = readOrEmpty(instanceId, path);
        if (current.isBlank()) {
            current = defaultIni(file);
        }
        String rendered = IniFile.mergeAndRender(current, sections);
        instanceFileService.writeTextFile(instanceId, path, rendered);
        log.info("DST INI 已保存: instanceId={}, file={}, path={}", instanceId, file, path);
    }

    // ========== cluster_token.txt ==========

    /** 读取 token（仅回传是否已设置与掩码，避免明文泄露） */
    public TokenState readToken(Long instanceId) {
        String path = DstConstants.clusterToken(resolveClusterName(instanceId));
        String token = readOrEmpty(instanceId, path).strip();
        boolean present = !token.isEmpty();
        return new TokenState(present, present ? token.substring(0, Math.min(6, token.length())) + "****" : "");
    }

    public void writeToken(Long instanceId, String token) {
        if (token == null || token.strip().isEmpty()) {
            throw new DstPluginException(DstPluginException.FILE, "token 不能为空");
        }
        instanceFileService.writeTextFile(instanceId,
                DstConstants.clusterToken(resolveClusterName(instanceId)), token.strip() + "\n");
    }

    public record TokenState(boolean present, String masked) {
    }

    // ========== leveldataoverride.lua（世界生成） ==========

    /**
     * 读取世界生成 lua（文件不存在返回默认模板）。
     *
     * @param shard master / caves
     */
    public String readWorldGen(Long instanceId, String shard) {
        String path = DstConstants.worldGenLua(resolveClusterName(instanceId), shard(shard));
        String content = readOrEmpty(instanceId, path);
        return content.isBlank() ? defaultWorldGen(shard) : content;
    }

    public void writeWorldGen(Long instanceId, String shard, String lua) {
        if (lua == null || lua.isBlank()) {
            throw new DstPluginException(DstPluginException.FILE, "世界生成内容不能为空");
        }
        instanceFileService.writeTextFile(instanceId,
                DstConstants.worldGenLua(resolveClusterName(instanceId), shard(shard)), lua);
    }

    /**
     * 世界生成预设（P1 仅默认预设 + 原始内容编辑）。
     */
    public Map<String, String> worldGenPresets(String shard) {
        return Map.of(
                "default", defaultWorldGen(shard),
                "caves_default", cavesWorldGen()
        );
    }

    private String defaultWorldGen(String shard) {
        if ("caves".equalsIgnoreCase(shard)) {
            return cavesWorldGen();
        }
        return """
                return {
                  override_enabled = true,
                  preset = "SURVIVAL_TOGETHER",
                }
                """;
    }

    private String cavesWorldGen() {
        return """
                return {
                  override_enabled = true,
                  preset = "SURVIVAL_TOGETHER_CAVES",
                }
                """;
    }

    // ========== 内部 ==========

    private String resolveClusterName(Long instanceId) {
        return instanceSupport.resolveEnv(instanceId).clusterName();
    }

    private String readOrEmpty(Long instanceId, String path) {
        try {
            return instanceFileService.exists(instanceId, path)
                    ? instanceFileService.readTextFile(instanceId, path)
                    : "";
        } catch (Exception e) {
            log.warn("DST 读取文件失败（按空处理）: instanceId={}, path={}, err={}",
                    instanceId, path, e.getMessage());
            return "";
        }
    }

    private String iniPath(String clusterName, String file) {
        return switch (file == null ? "" : file.toLowerCase()) {
            case "cluster" -> DstConstants.clusterIni(clusterName);
            case "master" -> DstConstants.serverIni(clusterName, DstConstants.SHARD_MASTER);
            case "caves" -> DstConstants.serverIni(clusterName, DstConstants.SHARD_CAVES);
            default -> throw new DstPluginException(DstPluginException.FILE,
                    "无效的 INI 文件标识: " + file + "（支持 cluster / master / caves）");
        };
    }

    private String defaultIni(String file) {
        return switch (file == null ? "" : file.toLowerCase()) {
            case "cluster" -> IniFile.defaultClusterIni();
            case "master" -> IniFile.defaultServerIni(true);
            case "caves" -> IniFile.defaultServerIni(false);
            default -> "";
        };
    }

    private String shard(String shard) {
        if ("caves".equalsIgnoreCase(shard)) {
            return DstConstants.SHARD_CAVES;
        }
        if ("master".equalsIgnoreCase(shard)) {
            return DstConstants.SHARD_MASTER;
        }
        throw new DstPluginException(DstPluginException.FILE, "无效的分片标识: " + shard + "（支持 master / caves）");
    }
}
