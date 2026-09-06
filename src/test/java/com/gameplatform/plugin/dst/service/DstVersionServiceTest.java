package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.InstanceFileService;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.vo.InstanceVO;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.Map;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link DstVersionService} 单元测试：论坛 HTML 解析、三级降级、缓存、本地版本读取。
 */
class DstVersionServiceTest {

    private static final String FORUM_HTML = """
            <div class="ipsDataItem">
            <a href="https://kleiforums.com/dst/670325-latest-update/" title="Update 670325">
              Update 670325
              <span class="ipsBadge ipsBadge_positive">Release</span>
            </a>
            <a href='https://kleiforums.com/dst/670400-dev-build/' title='Dev build'>
              Dev build（无 Release 徽章，应被忽略）
            </a>
            <a href="https://kleiforums.com/dst/670001-old/" title="Old">
              Old <span class="ipsBadge ipsBadge_negative">Old</span>
            </a>
            </div>
            """;

    // ========== 论坛 HTML 解析 ==========

    @Test
    void parseForumHtml_releaseEntryExtractsVersion() {
        OptionalInt v = DstVersionService.parseForumHtml(FORUM_HTML);
        assertThat(v).isPresent();
        assertThat(v.getAsInt()).isEqualTo(670325);
    }

    @Test
    void parseForumHtml_entryWithMultipleLinksTakesMax() {
        String html = """
                <a href="/dst/670001-a/">a <span class="ipsBadge ipsBadge_positive">Release</span>
                see also /dst/670999-b/</a>
                """;
        OptionalInt v = DstVersionService.parseForumHtml(html);
        assertThat(v).isPresent();
        assertThat(v.getAsInt()).isEqualTo(670999);
    }

    @Test
    void parseForumHtml_noBadgeEntryYieldsEmpty() {
        String html = "<a href='/dst/670400-dev/'>dev build only</a>";
        assertThat(DstVersionService.parseForumHtml(html)).isEmpty();
    }

    @Test
    void parseForumHtml_nullOrEmptyYieldsEmpty() {
        assertThat(DstVersionService.parseForumHtml(null)).isEmpty();
        assertThat(DstVersionService.parseForumHtml("")).isEmpty();
    }

    // ========== 纯数字文本解析（降级 API） ==========

    @Test
    void parseVersionText_plainNumber() {
        assertThat(DstVersionService.parseVersionText(" 670325\n").getAsInt()).isEqualTo(670325);
    }

    @Test
    void parseVersionText_nonNumericYieldsEmpty() {
        assertThat(DstVersionService.parseVersionText("abc")).isEmpty();
        assertThat(DstVersionService.parseVersionText("")).isEmpty();
        assertThat(DstVersionService.parseVersionText(null)).isEmpty();
    }

    // ========== 三级降级与缓存（覆写 httpGet 接缝） ==========

    /** 可编程的 httpGet 桩：url → 响应体；抛 IOException 模拟失败 */
    private static class FakeHttpService extends DstVersionService {
        final Map<String, String> responses;
        final java.util.List<String> requestedUrls = new java.util.ArrayList<>();
        int callCount = 0;

        FakeHttpService(Map<String, String> responses) {
            super(null, null);
            this.responses = responses;
        }

        @Override
        protected String httpGet(String url, Map<String, String> headers) throws IOException {
            callCount++;
            requestedUrls.add(url);
            String body = responses.get(url);
            if (body == null) {
                throw new IOException("simulated failure: " + url);
            }
            return body;
        }
    }

    @Test
    void fetchServerVersion_forumSucceeds() {
        FakeHttpService svc = new FakeHttpService(Map.of(
                "https://kleiforums.com/game-updates/dst/", FORUM_HTML));
        OptionalInt v = svc.fetchServerVersion();
        assertThat(v).hasValue(670325);
        assertThat(svc.requestedUrls).hasSize(1); // 第一个变体即成功
    }

    @Test
    void fetchServerVersion_forumFailsFallsBackToApi1() {
        FakeHttpService svc = new FakeHttpService(Map.of(
                "http://ver.tugos.cn/getLocalVersion", "670400\n"));
        OptionalInt v = svc.fetchServerVersion();
        assertThat(v).hasValue(670400);
        // 论坛 3 个变体 × 2 次尝试后走降级 API 1
        assertThat(svc.requestedUrls.stream().filter(u -> u.contains("kleiforums")).count()).isEqualTo(6);
        assertThat(svc.requestedUrls).anyMatch(u -> u.contains("tugos.cn"));
    }

    @Test
    void fetchServerVersion_allSourcesFailYieldsEmptyWithoutThrowing() {
        FakeHttpService svc = new FakeHttpService(Map.of());
        assertThat(svc.fetchServerVersion()).isEmpty();
    }

    @Test
    void getServerVersion_cachesWithinTtl() {
        FakeHttpService svc = new FakeHttpService(Map.of(
                "https://kleiforums.com/game-updates/dst/", FORUM_HTML));
        assertThat(svc.getServerVersion()).hasValue(670325);
        assertThat(svc.getServerVersion()).hasValue(670325);
        assertThat(svc.callCount).isEqualTo(1); // 第二次命中缓存
    }

    // ========== 版本比较（check 入口） ==========

    @Test
    void check_comparesLocalAgainstServer() {
        DstVersionService older = new DstVersionService(null, null) {
            @Override
            public OptionalInt getLocalVersion(Long id) {
                return OptionalInt.of(670325);
            }

            @Override
            public OptionalInt getServerVersion() {
                return OptionalInt.of(670400);
            }
        };
        assertThat(older.check(1L).updateAvailable()).isTrue();

        DstVersionService current = new DstVersionService(null, null) {
            @Override
            public OptionalInt getLocalVersion(Long id) {
                return OptionalInt.of(670400);
            }

            @Override
            public OptionalInt getServerVersion() {
                return OptionalInt.of(670325);
            }
        };
        assertThat(current.check(1L).updateAvailable()).isFalse();
    }

    // ========== 本地版本读取 ==========

    @Test
    void getLocalVersion_readsDefaultServerfilesPath() {
        InstanceFileService files = mock(InstanceFileService.class);
        when(files.readTextFile(Mockito.eq(1L), anyString())).thenReturn("670325\n");
        DstVersionService svc = new DstVersionService(nullSupport(), files);
        assertThat(svc.getLocalVersion(1L)).hasValue(670325);
    }

    @Test
    void getLocalVersion_configOverrideTakesPriority() {
        InstanceQueryService query = mock(InstanceQueryService.class);
        InstanceVO vo = new InstanceVO();
        vo.setGameCode("dst");
        vo.setConfigInfo(Map.of("dst", Map.of("versionFilePath", "custom/version.txt")));
        when(query.getInstanceById(1L)).thenReturn(vo);

        InstanceFileService files = mock(InstanceFileService.class);
        when(files.readTextFile(Mockito.eq(1L), contains("custom/version.txt"))).thenReturn("111\n");
        when(files.readTextFile(Mockito.eq(1L), contains("serverfiles/version.txt"))).thenReturn("222\n");

        DstVersionService svc = new DstVersionService(new DstInstanceSupport(query), files);
        assertThat(svc.getLocalVersion(1L)).hasValue(111);
    }

    @Test
    void getLocalVersion_missingFileYieldsEmpty() {
        InstanceFileService files = mock(InstanceFileService.class);
        when(files.readTextFile(Mockito.eq(1L), anyString()))
                .thenThrow(new RuntimeException("file not found"));
        DstVersionService svc = new DstVersionService(nullSupport(), files);
        assertThat(svc.getLocalVersion(1L)).isEmpty();
    }

    /** 不触达实例查询的空支撑（解析类测试用） */
    private static DstInstanceSupport nullSupport() {
        return new DstInstanceSupport(mock(InstanceQueryService.class)) {
            @Override
            public com.gameplatform.vo.InstanceVO getInstance(Long instanceId) {
                throw new RuntimeException("not used");
            }

            @Override
            public DstEnv resolveEnv(Long instanceId) {
                throw new RuntimeException("not used");
            }
        };
    }
}
