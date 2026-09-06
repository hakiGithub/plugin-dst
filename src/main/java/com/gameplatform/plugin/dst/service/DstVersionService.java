package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.service.InstanceFileService;
import com.gameplatform.vo.InstanceVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DST 游戏版本检测（ADR-0007 智能更新的版本信号源）。
 *
 * <p>本地版本：容器内 {@code serverfiles/version.txt} 首行整数
 * （linuxgsm-docker 数据卷 /data 下 serverfiles，属 R2 实测项；
 * 可用实例 configInfo {@code dst.versionFilePath} 覆盖）。
 *
 * <p>服务端版本三级降级（直译 DMP scheduler/utils.go:180-345）：
 * <ol>
 *   <li>Klei 论坛版本页 HTML 抓取（3 个 URL 变体 × 2 次尝试，
 *       强制 HTTP/1.1 + 浏览器 UA 规避 Cloudflare）</li>
 *   <li>降级 API ver.tugos.cn/getLocalVersion（纯数字文本）</li>
 *   <li>降级 API dstv.3moredays.com/version.txt</li>
 * </ol>
 * 服务端版本缓存 1 小时（对齐 DMP 每小时刷新）；本次抓取全部失败时回退陈旧缓存。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstVersionService {

    /** 服务端版本缓存 TTL（对齐 DMP 每小时刷新） */
    private static final long SERVER_CACHE_TTL_MS = 60 * 60 * 1000L;
    /** 论坛页最大读取字符数（对齐 DMP maxVersionPageSize = 8MB） */
    private static final int MAX_PAGE_CHARS = 8 << 20;
    /** 单请求超时 */
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(20);

    private static final String KLEI_VERSION_PAGE = "https://kleiforums.com/game-updates/dst/";
    private static final String[] KLEI_PAGE_VARIANTS = {"", "?rss=1", "?sortby=newest&sortdirection=desc"};
    private static final String FALLBACK_API_1 = "http://ver.tugos.cn/getLocalVersion";
    private static final String FALLBACK_API_2 = "https://dstv.3moredays.com/version.txt";

    private static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /** 论坛发布帖条目：href 指向 /dst/&lt;版本号&gt;-xxx 的 &lt;a&gt; 元素 */
    private static final Pattern RELEASE_ENTRY_RE = Pattern.compile(
            "(?is)<a\\b[^>]*\\bhref\\s*=\\s*[\"'][^\"']*/dst/[0-9]+-[^\"']*[\"'][^>]*>.*?</a>");
    /** 条目内 Release 徽章（ipsBadge_positive） */
    private static final Pattern RELEASE_BADGE_RE = Pattern.compile(
            "(?is)<span\\b[^>]*\\bclass\\s*=\\s*[\"'][^\"']*\\bipsBadge_positive\\b[^\"']*[\"'][^>]*>\\s*Release\\s*</span>");
    /** 从链接提取版本号 */
    private static final Pattern VERSION_LINK_RE = Pattern.compile("(?i)/dst/([0-9]+)-");

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    private final HttpClient http = HttpClient.newBuilder()
            // Cloudflare 对非浏览器指纹更敏感；对齐 DMP 强制 HTTP/1.1
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private volatile long serverCacheAt = 0L;
    private volatile Integer serverCacheValue = null;

    // ========== 本地版本 ==========

    /**
     * 读取本地游戏版本。
     *
     * @return 版本号；文件缺失/不可读/格式异常返回 empty
     */
    public OptionalInt getLocalVersion(Long instanceId) {
        for (String path : localVersionPathCandidates(instanceId)) {
            try {
                String content = instanceFileService.readTextFile(instanceId, path);
                if (content == null || content.isBlank()) {
                    continue;
                }
                return OptionalInt.of(Integer.parseInt(content.strip().split("\n")[0].trim()));
            } catch (Exception e) {
                log.debug("[DST] 读取本地版本文件失败: instanceId={}, path={}, {}",
                        instanceId, path, e.getMessage());
            }
        }
        return OptionalInt.empty();
    }

    /** 候选路径：configInfo dst.versionFilePath 覆盖优先，默认 serverfiles/version.txt */
    private List<String> localVersionPathCandidates(Long instanceId) {
        List<String> candidates = new ArrayList<>();
        try {
            InstanceVO vo = instanceSupport.getInstance(instanceId);
            String override = instanceSupport.dstConfigValue(vo, "versionFilePath", null);
            if (override != null && !override.isBlank()) {
                candidates.add(override);
            }
        } catch (Exception e) {
            log.debug("[DST] 读取实例配置失败，仅用默认版本文件路径: {}", e.getMessage());
        }
        candidates.add("serverfiles/version.txt");
        return candidates;
    }

    // ========== 服务端版本 ==========

    /**
     * 获取服务端最新版本（带 1 小时缓存；本次抓取全部失败时回退陈旧缓存）。
     */
    public synchronized OptionalInt getServerVersion() {
        long now = System.currentTimeMillis();
        if (serverCacheValue != null && now - serverCacheAt < SERVER_CACHE_TTL_MS) {
            return OptionalInt.of(serverCacheValue);
        }
        OptionalInt fetched = fetchServerVersion();
        if (fetched.isPresent()) {
            serverCacheValue = fetched.getAsInt();
            serverCacheAt = now;
            return fetched;
        }
        if (serverCacheValue != null) {
            log.warn("[DST] 服务端版本抓取失败，回退陈旧缓存（{}ms 前）: {}",
                    now - serverCacheAt, serverCacheValue);
            return OptionalInt.of(serverCacheValue);
        }
        return OptionalInt.empty();
    }

    /**
     * 读取缓存中的服务端版本（不发起网络请求；供只读展示接口使用）。
     */
    public OptionalInt getCachedServerVersion() {
        Integer v = serverCacheValue;
        return v == null ? OptionalInt.empty() : OptionalInt.of(v);
    }

    /** 三级降级抓取（不含缓存语义；httpGet 为测试接缝） */
    protected OptionalInt fetchServerVersion() {
        OptionalInt fromForum = fetchForumVersion();
        if (fromForum.isPresent()) {
            return fromForum;
        }
        for (String api : new String[]{FALLBACK_API_1, FALLBACK_API_2}) {
            try {
                OptionalInt v = parseVersionText(httpGet(api, Map.of("User-Agent", USER_AGENT)));
                if (v.isPresent()) {
                    log.info("[DST] 从降级 API 获取服务端版本成功: {} -> {}", api, v.getAsInt());
                    return v;
                }
                log.warn("[DST] 降级 API 返回无法解析的版本文本: {}", api);
            } catch (Exception e) {
                log.warn("[DST] 从降级 API 获取版本失败: {}, {}", api, e.getMessage());
            }
        }
        return OptionalInt.empty();
    }

    /** Klei 论坛页抓取：3 个 URL 变体 × 2 次尝试（对齐 DMP 重试节奏） */
    protected OptionalInt fetchForumVersion() {
        Map<String, String> headers = kleiHeaders();
        for (String variant : KLEI_PAGE_VARIANTS) {
            String url = KLEI_VERSION_PAGE + variant;
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    OptionalInt v = parseForumHtml(httpGet(url, headers));
                    if (v.isPresent()) {
                        log.info("[DST] 从 Klei 论坛获取服务端版本成功: {} -> {}", url, v.getAsInt());
                        return v;
                    }
                    // 页面可达但解析不出版本：换下一个 URL 变体
                    break;
                } catch (Exception e) {
                    if (attempt == 0) {
                        try {
                            Thread.sleep(400);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return OptionalInt.empty();
                        }
                    }
                    log.debug("[DST] Klei 论坛页抓取失败: url={}, attempt={}, {}", url, attempt, e.getMessage());
                }
            }
        }
        return OptionalInt.empty();
    }

    /** GET 并返回 2xx 响应体；非 2xx 或超长抛异常（测试覆写点） */
    protected String httpGet(String url, Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(HTTP_TIMEOUT).GET();
        headers.forEach(builder::header);
        HttpResponse<String> resp =
                http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("HTTP " + resp.statusCode() + " from " + url);
        }
        String body = resp.body() == null ? "" : resp.body();
        if (body.length() > MAX_PAGE_CHARS) {
            throw new IOException("version page exceeds " + MAX_PAGE_CHARS + " chars: " + url);
        }
        return body;
    }

    private Map<String, String> kleiHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        headers.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
        headers.put("Accept-Language", "en-US,en;q=0.9");
        headers.put("Cache-Control", "no-cache");
        headers.put("Pragma", "no-cache");
        headers.put("Sec-Fetch-Dest", "document");
        headers.put("Sec-Fetch-Mode", "navigate");
        headers.put("Sec-Fetch-Site", "none");
        headers.put("Sec-Fetch-User", "?1");
        headers.put("Upgrade-Insecure-Requests", "1");
        return headers;
    }

    // ========== 解析与比较（包级可见，供单测） ==========

    /**
     * 解析论坛版本页 HTML：取"带 Release 徽章的 /dst/&lt;n&gt;- 链接"中的最大版本号。
     * （直译 DMP releaseEntryRE / releaseBadgeRE / versionLinkRE 组合逻辑）
     */
    static OptionalInt parseForumHtml(String html) {
        int latest = 0;
        Matcher entries = RELEASE_ENTRY_RE.matcher(html == null ? "" : html);
        while (entries.find()) {
            String anchor = entries.group();
            if (!RELEASE_BADGE_RE.matcher(anchor).find()) {
                continue;
            }
            Matcher versions = VERSION_LINK_RE.matcher(anchor);
            while (versions.find()) {
                try {
                    int v = Integer.parseInt(versions.group(1));
                    if (v > latest) {
                        latest = v;
                    }
                } catch (NumberFormatException ignore) {
                    // 正则保证为数字，防御性忽略
                }
            }
        }
        return latest > 0 ? OptionalInt.of(latest) : OptionalInt.empty();
    }

    /** 解析纯数字文本版本（降级 API 返回 "670325\n" 之类） */
    static OptionalInt parseVersionText(String body) {
        if (body == null) {
            return OptionalInt.empty();
        }
        try {
            int v = Integer.parseInt(body.strip());
            return v > 0 ? OptionalInt.of(v) : OptionalInt.empty();
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    // ========== 检查入口 ==========

    /**
     * 完整版本检查（读本地 + 查服务端，不触发更新）。
     */
    public UpdateCheck check(Long instanceId) {
        OptionalInt local = getLocalVersion(instanceId);
        if (local.isEmpty()) {
            return new UpdateCheck(false, null, null,
                    "无法读取本地版本（serverfiles/version.txt 缺失或不可读，R2 实测项）");
        }
        OptionalInt server = getServerVersion();
        if (server.isEmpty()) {
            return new UpdateCheck(false, local.getAsInt(), null,
                    "无法获取服务端版本（论坛与两个降级 API 均失败，R7；本轮静默跳过）");
        }
        boolean available = server.getAsInt() > local.getAsInt();
        return new UpdateCheck(available, local.getAsInt(), server.getAsInt(),
                available ? "发现新版本 " + server.getAsInt() : "已是最新版本");
    }

    /**
     * 版本检查结果。
     */
    public record UpdateCheck(boolean updateAvailable, Integer localVersion,
                              Integer serverVersion, String message) {
    }
}
