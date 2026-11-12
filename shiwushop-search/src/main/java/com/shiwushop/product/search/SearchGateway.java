package com.shiwushop.product.search;

import com.shiwushop.common.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class SearchGateway {
    /** 向 OpenSearch 发送请求的 HTTP 客户端，连接超时为 2 秒。 */
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    /** 将业务对象与 JSON 相互转换。 */
    private final ObjectMapper json;
    /** OpenSearch 的访问地址，默认是本机 19200 端口。 */
    private final String baseUrl;

    /** 配置搜索服务地址；HTTP 客户端使用固定连接超时。 */
    public SearchGateway(ObjectMapper json,
                         @Value("${shop.search.url:http://127.0.0.1:19200}") String baseUrl) {
        this.json = json;
        this.baseUrl = baseUrl;
    }

    /** 为商品索引打开两分钟的 PIT 快照，供连续翻页使用。 */
    public String openPit() {
        JsonNode result = call("/shiwushop-products-read/_search/point_in_time?keep_alive=2m", null);
        String id = result.path("pit_id").asText();
        if (id.isBlank())
            throw new BusinessException(503, "搜索快照创建失败");
        return id;
    }

    /** 尽力释放 PIT；释放失败只记录日志，快照最终仍由搜索服务自动到期。 */
    public void closePit(String pit) {
        try {
            JsonNode closed = send("/_search/point_in_time", json.writeValueAsString(Map.of("pit_id", List.of(pit))),
                    "application/json", "DELETE").path("pits");
            if (!closed.isArray() || closed.size() != 1 || !closed.get(0).path("successful").asBoolean()
                    || !pit.equals(closed.get(0).path("pit_id").asText())) {
                log.warn("搜索快照释放未成功");
            }
        } catch (RuntimeException e) {
            // PIT 仍会按 keep_alive 到期；清理失败不能覆盖列表结果或原始异常。
            log.warn("搜索快照释放失败：{}", e.getClass().getSimpleName());
        }
    }

    /** 在已打开的 PIT 上执行搜索请求。 */
    public JsonNode search(Map<String, Object> body) {
        return call("/_search", body);
    }

    /** 查询指定类型的只读索引别名，用于候选和搜索建议。 */
    public JsonNode searchIndex(String index, Map<String, Object> body) {
        return call("/shiwushop-" + index + "-read/_search", body);
    }

    /** 发送 NDJSON 批量索引或删除操作，并等待搜索刷新完成。 */
    public JsonNode bulk(String ndjson) {
        return send("/_bulk?refresh=wait_for", ndjson, "application/x-ndjson");
    }

    /** 把结构化请求体序列化为 JSON 后交给统一 HTTP 发送入口。 */
    private JsonNode call(String path, Object body) {
        return send(path, body == null ? "" : json.writeValueAsString(body), "application/json");
    }

    /** 以 POST 方法发送搜索请求。 */
    private JsonNode send(String path, String payload, String contentType) {
        return send(path, payload, contentType, "POST");
    }

    /**
     * 设置请求超时并解析搜索响应；非成功状态转为服务故障。
     * PIT 已失效的搜索返回 410，让客户端丢弃旧游标重新加载。
     */
    private JsonNode send(String path, String payload, String contentType, String method) {
        try {
            // PIT 清理是尽力操作，末页不等待完整的搜索请求超时。
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(method.equals("DELETE") ? 1 : 5))
                    .header("Content-Type", contentType)
                    .method(method, HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            // PIT 被 OpenSearch 清理时让前端重载首批，不能继续沿用旧排序位置。
            if (response.statusCode() == 404 && path.equals("/_search")) {
                throw new BusinessException(410, "列表游标已过期，请重新加载");
            }
            if (response.statusCode() / 100 != 2) {
                throw new BusinessException(503, "搜索服务暂不可用");
            }
            return json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "搜索请求中断", e);
        } catch (IOException e) {
            throw new BusinessException(503, "搜索服务暂不可用", e);
        }
    }
}
