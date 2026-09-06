package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * DST 玩家名单管理：adminlist.txt（管理员）、blocklist.txt（黑名单）、
 * whitelist.txt（白名单）。
 *
 * <p>格式为每行一个 Klei 用户 ID（KU_xxxx），直接读写集群目录文件（ADR-0003）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstPlayerService {

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    public enum ListType {
        ADMIN("adminlist.txt"),
        BLOCK("blocklist.txt"),
        WHITELIST("whitelist.txt");

        private final String fileName;

        ListType(String fileName) {
            this.fileName = fileName;
        }

        static ListType of(String type) {
            if ("block".equalsIgnoreCase(type)) {
                return BLOCK;
            }
            if ("whitelist".equalsIgnoreCase(type)) {
                return WHITELIST;
            }
            return ADMIN;
        }
    }

    public List<String> readList(Long instanceId, String type) {
        String path = listPath(instanceId, type);
        try {
            if (!instanceFileService.exists(instanceId, path)) {
                return List.of();
            }
            List<String> ids = new ArrayList<>();
            for (String line : instanceFileService.readTextFile(instanceId, path).split("\r?\n")) {
                if (!line.strip().isEmpty()) {
                    ids.add(line.strip());
                }
            }
            return ids;
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE, "读取名单失败: " + e.getMessage(), e);
        }
    }

    public void writeList(Long instanceId, String type, List<String> ids) {
        List<String> cleaned = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                String s = id == null ? "" : id.strip();
                if (!s.isEmpty() && !cleaned.contains(s)) {
                    cleaned.add(s);
                }
            }
        }
        instanceFileService.writeTextFile(instanceId, listPath(instanceId, type),
                String.join("\n", cleaned) + (cleaned.isEmpty() ? "" : "\n"));
        log.info("DST 名单已保存: instanceId={}, type={}, count={}", instanceId, type, cleaned.size());
    }

    public void addEntry(Long instanceId, String type, String userId) {
        String id = userId == null ? "" : userId.strip();
        if (id.isEmpty() || id.contains("\n") || id.contains(" ")) {
            throw new DstPluginException(DstPluginException.FILE, "无效的用户 ID: " + userId);
        }
        List<String> ids = new ArrayList<>(readList(instanceId, type));
        if (!ids.contains(id)) {
            ids.add(id);
            writeList(instanceId, type, ids);
        }
    }

    public void removeEntry(Long instanceId, String type, String userId) {
        List<String> ids = new ArrayList<>(readList(instanceId, type));
        ids.remove(userId == null ? "" : userId.strip());
        writeList(instanceId, type, ids);
    }

    private String listPath(Long instanceId, String type) {
        return DstConstants.clusterDir(instanceSupport.resolveEnv(instanceId).clusterName())
                + "/" + ListType.of(type).fileName;
    }
}
