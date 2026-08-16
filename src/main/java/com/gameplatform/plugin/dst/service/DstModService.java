package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DST Mod 管理：modoverrides.lua 的结构化读写 + 创意工坊 mod 信息查询。
 *
 * <p>modoverrides.lua 形如：
 * <pre>
 * return {
 *   ["workshop-12345"]={ configuration_options={ }, enabled=true },
 * }
 * </pre>
 * 解析用正则抽取 {@code ["workshop-<id>"]} 条目与 enabled 状态；
 * 保存时由结构化列表确定性重生成整个文件（modoverrides 无手改保留需求，
 * 与 cluster.ini 的合并语义不同——ADR-0003 的"保留未知项"原则在此不适用，
 * 因为 Lua 表无法无损往返）。
 *
 * <p>mod 名称经 Steam PublishedFileDetails API 查询（GET 公开接口）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstModService {

    private static final Pattern MOD_ENTRY_PATTERN =
            Pattern.compile("\\[\"workshop-(\\d+)\"\\]\\s*=\\s*\\{(.*?)\\}", Pattern.DOTALL);
    private static final Pattern ENABLED_PATTERN =
            Pattern.compile("enabled\\s*=\\s*(true|false)");

    private static final String STEAM_API =
            "https://api.steampowered.com/ISteamRemoteStorage/GetPublishedFileDetails/v1/";

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;
    private final RestTemplate restTemplate = new RestTemplate();

    @Data
    public static class ModEntry {
        private String workshopId;
        private boolean enabled;
        /** Steam 创意工坊标题（懒查询填充，可能为 null） */
        private String title;
    }

    /**
     * 读取分片已启用的 mod 列表。
     *
     * @param shard master / caves
     */
    public List<ModEntry> listMods(Long instanceId, String shard) {
        String path = modOverridesPath(instanceId, shard);
        String content;
        try {
            content = instanceFileService.exists(instanceId, path)
                    ? instanceFileService.readTextFile(instanceId, path) : "";
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE, "读取 modoverrides.lua 失败: " + e.getMessage(), e);
        }
        List<ModEntry> mods = new ArrayList<>();
        Matcher m = MOD_ENTRY_PATTERN.matcher(content);
        while (m.find()) {
            ModEntry entry = new ModEntry();
            entry.setWorkshopId(m.group(1));
            Matcher enabled = ENABLED_PATTERN.matcher(m.group(2));
            entry.setEnabled(enabled.find() && "true".equals(enabled.group(1)));
            mods.add(entry);
        }
        return mods;
    }

    /**
     * 保存 mod 列表（确定性重生成 modoverrides.lua）。
     */
    public void saveMods(Long instanceId, String shard, List<ModEntry> mods) {
        StringBuilder sb = new StringBuilder("return {\n");
        if (mods != null) {
            for (ModEntry mod : mods) {
                String id = mod.getWorkshopId() == null ? "" : mod.getWorkshopId().strip();
                if (id.isEmpty() || !id.matches("\\d+")) {
                    throw new DstPluginException(DstPluginException.FILE, "无效的创意工坊 ID: " + mod.getWorkshopId());
                }
                sb.append("  [\"workshop-").append(id).append("\"]={ configuration_options={  }, enabled=")
                        .append(mod.isEnabled()).append(" },\n");
            }
        }
        sb.append("}\n");
        instanceFileService.writeTextFile(instanceId, modOverridesPath(instanceId, shard), sb.toString());
        log.info("DST modoverrides 已保存: instanceId={}, shard={}, count={}",
                instanceId, shard, mods == null ? 0 : mods.size());
    }

    /**
     * 查询创意工坊 mod 标题（批量）。查询失败的条目返回 null 标题。
     */
    public Map<String, String> fetchTitles(List<String> workshopIds) {
        Map<String, String> titles = new LinkedHashMap<>();
        for (String id : workshopIds) {
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("itemcount", "1");
                form.add("publishedfileids[0]", id);
                Map<?, ?> resp = restTemplate.postForObject(STEAM_API,
                        new HttpEntity<>(form, headers), Map.class);
                Object details = ((Map<?, ?>) resp.get("response")).get("publishedfiledetails");
                if (details instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> detail) {
                    Object title = detail.get("title");
                    titles.put(id, title == null ? null : title.toString());
                }
            } catch (Exception e) {
                log.warn("Steam API 查询失败: id={}, err={}", id, e.getMessage());
                titles.put(id, null);
            }
        }
        return titles;
    }

    private String modOverridesPath(Long instanceId, String shard) {
        return DstConstants.clusterDir(instanceSupport.resolveEnv(instanceId).clusterName())
                + "/" + shardOf(shard) + "/modoverrides.lua";
    }

    private String shardOf(String shard) {
        if ("caves".equalsIgnoreCase(shard)) {
            return DstConstants.SHARD_CAVES;
        }
        if ("master".equalsIgnoreCase(shard)) {
            return DstConstants.SHARD_MASTER;
        }
        throw new DstPluginException(DstPluginException.FILE, "无效的分片标识: " + shard);
    }
}
