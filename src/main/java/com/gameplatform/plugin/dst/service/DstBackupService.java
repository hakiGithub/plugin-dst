package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.FileAccessService.FileInfo;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * DST 集群备份：tar 打包集群目录到容器 /data/backups/。
 *
 * <p>备份 = {@code docker exec <容器> tar -czf /data/backups/<name>.tar.gz
 * -C /data/.klei/DoNotStarveTogether <cluster>}；恢复为反向解包（要求服务器已停止）。
 * 备份清单直接列文件（ADR-0003：文件为事实源，不另建索引）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstBackupService {

    public static final String BACKUP_DIR = "backups";
    private static final DateTimeFormatter NAME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    public record BackupFile(String name, long size, long lastModified) {
    }

    /**
     * 构造备份命令（由 BackupTaskHandler 在任务线程中执行）。
     */
    public String buildBackupCommand(DstEnv env) {
        return buildBackupCommand(env, "dst-backup-");
    }

    /**
     * 构造备份命令（前缀区分常规备份与恢复前安全备份）。
     */
    public String buildBackupCommand(DstEnv env, String namePrefix) {
        String fileName = namePrefix + LocalDateTime.now().format(NAME_FORMAT) + ".tar.gz";
        return String.format(
                "docker exec %s tar -czf /data/%s/%s -C /data/%s %s",
                env.containerName(), BACKUP_DIR, fileName,
                DstConstants.KLEI_BASE, env.clusterName());
    }

    /**
     * 构造恢复命令（覆盖集群目录，要求服务器已停止）。
     */
    public String buildRestoreCommand(DstEnv env, String backupName) {
        requireBackupName(backupName);
        String kleiBase = DstConstants.KLEI_BASE.substring(0, DstConstants.KLEI_BASE.length() - 1);
        return String.format(
                "docker exec %s sh -c 'mkdir -p /data/%s && tar -xzf /data/%s/%s -C /data/%s'",
                env.containerName(), kleiBase, BACKUP_DIR, backupName, kleiBase);
    }

    public List<BackupFile> listBackups(Long instanceId) {
        try {
            List<FileInfo> files =
                    instanceFileService.listFiles(instanceId, BACKUP_DIR);
            return files.stream()
                    .filter(f -> !f.isDirectory() && f.getName().endsWith(".tar.gz"))
                    .map(f -> new BackupFile(f.getName(), f.getSize(), f.getLastModified()))
                    .sorted((a, b) -> Long.compare(b.lastModified(), a.lastModified()))
                    .toList();
        } catch (Exception e) {
            // 目录尚不存在（从未备份过）按空列表处理
            log.info("DST 备份目录不存在或不可读，按空处理: {}", e.getMessage());
            return List.of();
        }
    }

    public void deleteBackup(Long instanceId, String backupName) {
        requireBackupName(backupName);
        try {
            instanceFileService.deleteFile(instanceId, BACKUP_DIR + "/" + backupName);
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE, "删除备份失败: " + e.getMessage(), e);
        }
    }

    public byte[] downloadBackup(Long instanceId, String backupName) {
        requireBackupName(backupName);
        try {
            return instanceFileService.downloadFileToMemory(instanceId, BACKUP_DIR + "/" + backupName);
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE, "下载备份失败: " + e.getMessage(), e);
        }
    }

    private void requireBackupName(String backupName) {
        if (backupName == null || !backupName.matches("[\\w.-]+\\.tar\\.gz")) {
            throw new DstPluginException(DstPluginException.FILE, "非法的备份文件名: " + backupName);
        }
    }
}
