package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.dto.ModDTOs;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 创意工坊信息与下载提交（DMP app/mod 域移植）。
 *
 * <p>Steam 接口：
 * <ul>
 *   <li>按 ID 批量详情：ISteamRemoteStorage/GetPublishedFileDetails（无需 API Key）</li>
 *   <li>文本搜索：IPublishedFileService/QueryFiles（<b>需要 Steam Web API Key</b>，
 *       经实例 configInfo {@code dst.steamApiKey} 配置——DMP 内置了自己的 key，
 *       本插件不搬运第三方 key，未配置时搜索不可用、详情/下载不受影响）</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
public class DstWorkshopService {

    private static final String DETAILS_API =
            "https://api.steampowered.com/ISteamRemoteStorage/GetPublishedFileDetails/v1/";
    private static final String SEARCH_API =
            "https://api.steampowered.com/IPublishedFileService/QueryFiles/v1/";

    private final DstInstanceSupport instanceSupport;
    private final RestTemplate restTemplate = new RestTemplate();

    public DstWorkshopService(DstInstanceSupport instanceSupport) {
        this.instanceSupport = instanceSupport;
    }

    /** 查询工坊标题（批量，查询失败的条目标题为 null） */
    public Map<String, String> fetchTitles(List<String> workshopIds) {
        Map<String, String> titles = new LinkedHashMap<>();
        for (ModDTOs.WorkshopItemDTO item : fetchDetails(workshopIds)) {
            titles.put(item.getId(), item.getTitle());
        }
        for (String id : workshopIds) {
            titles.putIfAbsent(id, null);
        }
        return titles;
    }

    /**
     * 按 ID 批量查询工坊详情。
     */
    public List<ModDTOs.WorkshopItemDTO> fetchDetails(List<String> workshopIds) {
        List<ModDTOs.WorkshopItemDTO> items = new ArrayList<>();
        if (workshopIds == null || workshopIds.isEmpty()) {
            return items;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("itemcount", String.valueOf(workshopIds.size()));
            for (int i = 0; i < workshopIds.size(); i++) {
                form.add("publishedfileids[" + i + "]", workshopIds.get(i));
            }
            Map<?, ?> resp = restTemplate.postForObject(DETAILS_API,
                    new HttpEntity<>(form, headers), Map.class);
            Object details = resp == null ? null
                    : ((Map<?, ?>) resp.get("response")).get("publishedfiledetails");
            if (details instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> detail) {
                        items.add(toItem(detail));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Steam 详情查询失败: ids={}, err={}", workshopIds, e.getMessage());
        }
        return items;
    }

    /**
     * 文本搜索工坊 mod（QueryFiles，需 dst.steamApiKey）。
     *
     * <p>参数对齐 DMP SearchMod：server 相关 mod 过滤（server_only_mod /
     * all_clients_require_mod，match_all_tags=false）、中文 language=6。
     */
    public ModDTOs.WorkshopSearchResultDTO search(String searchText, int page, int pageSize, Long instanceId) {
        String apiKey = steamApiKey(instanceId);
        if (apiKey == null || apiKey.isBlank()) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "文本搜索需要在实例配置 dst.steamApiKey（Steam Web API Key，QueryFiles 接口要求）；"
                            + "按 ID 查询详情与下载无需 Key");
        }
        try {
            String url = UriComponentsBuilder.fromHttpUrl(SEARCH_API)
                    .queryParam("appid", "322330")
                    .queryParam("return_vote_data", "true")
                    .queryParam("return_children", "true")
                    .queryParam("requiredtags[0]", "server_only_mod")
                    .queryParam("requiredtags[1]", "all_clients_require_mod")
                    .queryParam("match_all_tags", "false")
                    .queryParam("language", "6")
                    .queryParam("key", apiKey)
                    .queryParam("page", Math.max(page, 1))
                    .queryParam("numperpage", Math.min(Math.max(pageSize, 1), 50))
                    .queryParam("search_text", searchText == null ? "" : searchText)
                    .toUriString();
            Map<?, ?> resp = restTemplate.getForObject(url, Map.class);
            ModDTOs.WorkshopSearchResultDTO data = new ModDTOs.WorkshopSearchResultDTO();
            if (resp == null || !(resp.get("response") instanceof Map<?, ?> response)) {
                data.setTotal(0);
                data.setRows(List.of());
                return data;
            }
            data.setTotal(response.get("total") instanceof Number n ? n.longValue() : 0);
            List<ModDTOs.WorkshopItemDTO> rows = new ArrayList<>();
            if (response.get("publishedfiledetails") instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> detail) {
                        rows.add(toItem(detail));
                    }
                }
            }
            data.setRows(rows);
            return data;
        } catch (DstPluginException e) {
            throw e;
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "Steam 工坊搜索失败: " + e.getMessage(), e);
        }
    }

    private String steamApiKey(Long instanceId) {
        try {
            var vo = instanceSupport.getInstance(instanceId);
            return instanceSupport.dstConfigValue(vo, "steamApiKey", null);
        } catch (Exception e) {
            log.debug("读取 dst.steamApiKey 失败: {}", e.getMessage());
            return null;
        }
    }

    private ModDTOs.WorkshopItemDTO toItem(Map<?, ?> detail) {
        ModDTOs.WorkshopItemDTO item = new ModDTOs.WorkshopItemDTO();
        item.setId(String.valueOf(detail.get("publishedfileid")));
        Object title = detail.get("title");
        item.setTitle(title == null ? null : title.toString());
        item.setPreviewUrl(strOrNull(detail.get("preview_url")));
        item.setDescription(strOrNull(detail.get("file_description")));
        item.setFileSize(parseLong(detail.get("file_size")));
        item.setTimeUpdated(parseLong(detail.get("time_updated")));
        item.setSubscriptions(parseLong(detail.get("subscriptions")));
        return item;
    }

    private static String strOrNull(Object v) {
        return v == null ? null : v.toString();
    }

    /** Steam 对 file_size 等字段返回字符串数字，容错解析 */
    private static Long parseLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.parseLong(v.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
