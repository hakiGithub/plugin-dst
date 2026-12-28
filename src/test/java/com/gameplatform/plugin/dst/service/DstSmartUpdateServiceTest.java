package com.gameplatform.plugin.dst.service;

import com.gameplatform.common.result.PageResult;
import com.gameplatform.plugin.dst.extension.SmartUpdateResource;
import com.gameplatform.plugin.dst.extension.SmartUpdateSpec;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.extension.ExtensionClient;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskResult;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link DstSmartUpdateService} 路径单测：最新/待更新/有人在线/更新失败/自清理。
 */
class DstSmartUpdateServiceTest {

    private static final long INSTANCE_ID = 1L;
    private static final String MARK_RE = "\\[DSTMARK:([0-9a-f]{8})\\] PLAYERS ";

    private ExtensionClient extensionClient;
    private TaskService taskService;
    private DstScheduleAdminService scheduleAdmin;
    private InstanceQueryService instanceQueryService;
    private DstVersionService versionService;
    private DstConsoleService consoleService;
    private DstInstanceSupport instanceSupport;
    private DstPlayerSamplingEngine samplingEngine;
    private TaskContext taskContext;
    private DstSmartUpdateService service;

    @BeforeEach
    void setUp() {
        extensionClient = mock(ExtensionClient.class);
        taskService = mock(TaskService.class);
        scheduleAdmin = mock(DstScheduleAdminService.class);
        instanceQueryService = mock(InstanceQueryService.class);
        versionService = mock(DstVersionService.class);
        consoleService = mock(DstConsoleService.class);
        instanceSupport = mock(DstInstanceSupport.class);
        samplingEngine = mock(DstPlayerSamplingEngine.class);
        taskContext = mock(TaskContext.class);
        lenient().when(taskContext.isCancelled()).thenReturn(false);
        lenient().when(taskContext.isTimeout()).thenReturn(false);
        // 默认采样不可用 → 走实时查询回退通道（各测试用 stubPlayers 控制在线数）
        lenient().when(samplingEngine.latestOnlineCount(org.mockito.ArgumentMatchers.anyLong())).thenReturn(-1);

        service = new DstSmartUpdateService(extensionClient, taskService, scheduleAdmin,
                instanceQueryService, versionService, consoleService, instanceSupport, samplingEngine);
        service.start(); // 初始化等待线程池（生产环境由 @PostConstruct 调用）
    }

    private void stubVersions(Integer local, Integer server, boolean available) {
        when(versionService.check(INSTANCE_ID)).thenReturn(
                new DstVersionService.UpdateCheck(available, local, server,
                        available ? "发现新版本" : "已是最新版本"));
    }

    /** 在线玩家数桩：捕获注入的 Lua 提取标记，构造对应日志行 */
    private void stubPlayers(int players) throws Exception {
        when(instanceSupport.resolveEnv(INSTANCE_ID)).thenReturn(
                new DstEnv(INSTANCE_ID, 2L, "container", "cluster", "dstserver", "linuxgsm"));
        ArgumentCaptor<String> lua = ArgumentCaptor.forClass(String.class);
        lenient().doNothing().when(consoleService).sendCommand(eq(INSTANCE_ID), lua.capture());
        lenient().when(consoleService.tailServerLog(any(), anyString(), anyInt())).thenAnswer(inv -> {
            String injected = lua.getValue();
            Matcher m = Pattern.compile(MARK_RE).matcher(injected);
            if (!m.find()) {
                return "";
            }
            return "[2026-09-06 04:00:00]: " + m.group(0) + "\t" + players + "\n";
        });
    }

    @Test
    void check_alreadyLatestSucceedsWithoutUpdate() {
        stubVersions(670325, 670325, false);
        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("已是最新版本");
        verify(taskService, never()).submit(any(TaskSubmitRequest.class));
    }

    @Test
    void check_localVersionMissingFails() {
        when(versionService.check(INSTANCE_ID)).thenReturn(
                new DstVersionService.UpdateCheck(false, null, null, "无法读取本地版本"));
        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).contains("无法读取本地版本");
        verify(taskService, never()).submit(any(TaskSubmitRequest.class));
    }

    @Test
    void check_updateAvailableAndEmptyRunsUpdateThenRestart() throws Exception {
        stubVersions(670325, 670400, true);
        stubPlayers(0);

        TaskVO task = new TaskVO();
        task.setId("task-1");
        task.setStatus("COMPLETED");
        when(taskService.submit(any(TaskSubmitRequest.class))).thenReturn("task-1");
        when(taskService.getTask("task-1")).thenReturn(task);
        when(instanceQueryService.restartInstance(INSTANCE_ID)).thenReturn(true);

        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("已更新到新版本并重启实例");
        verify(instanceQueryService).restartInstance(INSTANCE_ID);
        // 提交的是 game-update 任务
        ArgumentCaptor<com.gameplatform.plugin.task.TaskSubmitRequest> req =
                ArgumentCaptor.forClass(com.gameplatform.plugin.task.TaskSubmitRequest.class);
        verify(taskService).submit(req.capture());
        assertThat(req.getValue().getTaskType()).isEqualTo("game-update");
    }

    @Test
    void check_updateTaskFailedPropagatesFailure() throws Exception {
        stubVersions(670325, 670400, true);
        stubPlayers(0);

        TaskVO task = new TaskVO();
        task.setId("task-1");
        task.setStatus("FAILED");
        task.setErrorMessage("steamcmd 超时");
        when(taskService.submit(any(TaskSubmitRequest.class))).thenReturn("task-1");
        when(taskService.getTask("task-1")).thenReturn(task);

        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).contains("steamcmd 超时");
        verify(instanceQueryService, never()).restartInstance(anyLong());
    }

    @Test
    void check_playersOnlineEnqueuesWaiterWithoutUpdate() throws Exception {
        stubVersions(670325, 670400, true);
        stubPlayers(2);

        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("转入无人等待");
        verify(taskService, never()).submit(any(TaskSubmitRequest.class));
        verify(instanceQueryService, never()).restartInstance(anyLong());
    }

    @Test
    void check_playerQueryFailureTreatedAsOnline() throws Exception {
        stubVersions(670325, 670400, true);
        // resolveEnv 失败 → countOnlinePlayers 返回 -1 → 按"有人在线"保守处理
        when(instanceSupport.resolveEnv(INSTANCE_ID))
                .thenThrow(new com.gameplatform.plugin.dst.exception.DstPluginException(
                        com.gameplatform.plugin.dst.exception.DstPluginException.BUSINESS, "实例不存在: 1"));

        TaskResult result = service.checkAndMaybeUpdate(taskContext, INSTANCE_ID);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("转入无人等待");
        verify(taskService, never()).submit(any(TaskSubmitRequest.class));
    }

    @Test
    void cleanupInstance_removesPlanAndConfig() {
        SmartUpdateResource resource = new SmartUpdateResource();
        resource.setId("99"); // 雪花 ID 字符串化
        SmartUpdateSpec spec = new SmartUpdateSpec();
        spec.setInstanceId(INSTANCE_ID);
        resource.setSpec(spec);
        when(extensionClient.listAll(SmartUpdateResource.class)).thenReturn(List.of(resource));

        service.cleanupInstance(INSTANCE_ID);

        // 计划清理统一走管理层 cleanupAll（覆盖本插件全部类型）+ 采样数据清理
        verify(scheduleAdmin).cleanupAll(INSTANCE_ID);
        verify(samplingEngine).cleanupInstance(INSTANCE_ID);
        verify(extensionClient).deleteById(SmartUpdateResource.class, "99");
    }
}
