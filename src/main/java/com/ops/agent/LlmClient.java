package com.ops.agent;

import com.google.gson.*;
import com.ops.agent.model.Message;
import com.ops.agent.model.Message.ContentBlock;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * LLM API 客户端（OpenAI Chat Completions 兼容接口）
 * 支持 非流式 chat() 和 流式 chatStream()
 */
public class LlmClient {

    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final HttpClient http;
    private final Gson gson;

    private static final String TOOLS_JSON = "[" +
        "{" +
        "  \"type\": \"function\"," +
        "  \"function\": {" +
        "    \"name\": \"bash\"," +
        "    \"description\": \"Execute shell command on the server. Common patterns:\\n" +
        "- Read files: cat/head/tail, grep/find/ls, wc -l\\n" +
        "- Write files: echo 'content' > file, sed -i 's/old/new/g' file\\n" +
        "- System info: top, df -h, free -m, ps aux, netstat -tlnp\\n" +
        "- Install software: apt-get install, yum install, pip install\\n" +
        "- Service management: systemctl start/stop/status\"," +
        "    \"parameters\": {" +
        "      \"type\": \"object\"," +
        "      \"properties\": {" +
        "        \"command\": {\"type\": \"string\", \"description\": \"Shell command to execute\"}" +
        "      }," +
        "      \"required\": [\"command\"]" +
        "    }" +
        "  }" +
        "}" +
        "]";

    public LlmClient(String apiKey, String baseUrl, String model) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
        this.gson = new Gson();
    }

    /**
     * 构建请求体 JSON
     */
    private String buildRequestBody(String systemPrompt, List<Message> history) {
        JsonArray messagesArr = new JsonArray();
        JsonObject sysMsg = new JsonObject();
        sysMsg.addProperty("role", "system");
        sysMsg.addProperty("content", systemPrompt);
        messagesArr.add(sysMsg);
        for (Message msg : history) {
            messagesArr.add(serializeMessage(msg));
        }

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("messages", messagesArr);
        body.add("tools", gson.fromJson(TOOLS_JSON, JsonArray.class));
        body.addProperty("max_tokens", 4096);
        body.addProperty("parallel_tool_calls", false);
        return gson.toJson(body);
    }

    /**
     * 非流式调用（原有逻辑不变）
     */
    public Message chat(String systemPrompt, List<Message> history) throws IOException {
        String bodyJson = buildRequestBody(systemPrompt, history);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                .timeout(Duration.ofSeconds(120))
                .build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("LLM request interrupted", e);
        }

        if (response.statusCode() != 200) {
            throw new IOException("LLM API error " + response.statusCode() + ": " + response.body());
        }

        return parseResponse(response.body());
    }

    /**
     * 流式调用：每收到一段文本就通过 onText 回调输出，最终返回完整 Message
     * @param onText 收到文本增量时的回调（可为null）
     */
    public Message chatStream(String systemPrompt, List<Message> history, Consumer<String> onText) throws IOException {
        System.out.println("[DEBUG] LlmClient.chatStream 开始调用 LLM");
        String bodyJson = buildRequestBody(systemPrompt, history);
        // 加上 stream=true
        bodyJson = bodyJson.substring(0, bodyJson.length() - 1) + ",\"stream\":true}";
        System.out.println("[DEBUG] LLM 请求内容:\n" + bodyJson);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                .timeout(Duration.ofSeconds(30))
                .build();

        // 用 BodyHandlers.ofLines 获取行流
        System.out.println("[DEBUG] 准备发送 HTTP 请求...");
        HttpResponse<Stream<String>> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofLines());
            System.out.println("[DEBUG] HTTP 请求已发送，响应状态码: " + response.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("LLM stream interrupted", e);
        }

        if (response.statusCode() != 200) {
            // 读取错误体
            String errBody = response.body().collect(Collectors.joining("\n"));
            System.err.println("[ERROR] LLM API 返回错误 " + response.statusCode() + ":\n" + errBody);
            throw new IOException("LLM API error " + response.statusCode() + ": " + errBody);
        }

        // 解析 SSE 流
        StringBuilder fullText = new StringBuilder();
        String toolCallId = null;
        String toolCallName = null;
        StringBuilder toolCallArgs = new StringBuilder();
        String finishReason = "";

        for (String line : response.body().collect(Collectors.toList())) {
            System.out.println("[DEBUG] SSE 响应行: " + line);
            if (line == null || line.isEmpty()) continue;
            if (!line.startsWith("data: ")) continue;
            String data = line.substring(6).trim();
            if ("[DONE]".equals(data)) break;

            try {
                JsonObject chunk = gson.fromJson(data, JsonObject.class);
                JsonObject delta = chunk.getAsJsonArray("choices").get(0).getAsJsonObject();

                if (delta.has("finish_reason") && !delta.get("finish_reason").isJsonNull()) {
                    finishReason = delta.get("finish_reason").getAsString();
                }

                JsonObject deltaObj = delta.has("delta") ? delta.getAsJsonObject("delta") : new JsonObject();

                // 文本增量
                if (deltaObj.has("content") && !deltaObj.get("content").isJsonNull()) {
                    String text = deltaObj.get("content").getAsString();
                    fullText.append(text);
                    if (onText != null) {
                        onText.accept(text);
                    }
                }

                // 工具调用增量
                if (deltaObj.has("tool_calls") && !deltaObj.get("tool_calls").isJsonNull()) {
                    for (JsonElement tcElem : deltaObj.getAsJsonArray("tool_calls")) {
                        JsonObject tc = tcElem.getAsJsonObject();
                        if (tc.has("id") && !tc.get("id").isJsonNull()) {
                            toolCallId = tc.get("id").getAsString();
                        }
                        if (tc.has("function")) {
                            JsonObject func = tc.getAsJsonObject("function");
                            if (func.has("name") && !func.get("name").isJsonNull()) {
                                toolCallName = func.get("name").getAsString();
                            }
                            if (func.has("arguments") && !func.get("arguments").isJsonNull()) {
                                toolCallArgs.append(func.get("arguments").getAsString());
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // 解析失败的chunk跳过
            }
        }

        // 组装最终 Message
        List<ContentBlock> blocks = new ArrayList<>();
        if (fullText.length() > 0) {
            blocks.add(new ContentBlock("text", fullText.toString()));
        }
        if (toolCallId != null) {
            Object input = gson.fromJson(toolCallArgs.toString(), Object.class);
            blocks.add(new ContentBlock("tool_use", toolCallId, toolCallName, input));
        }

        return new Message("assistant", blocks);
    }

    /**
     * 序列化消息为 OpenAI 格式
     */
    @SuppressWarnings("unchecked")
    private JsonObject serializeMessage(Message msg) {
        JsonObject obj = new JsonObject();
        obj.addProperty("role", msg.getRole());

        if (msg.getContent() instanceof String) {
            obj.addProperty("content", (String) msg.getContent());
            return obj;
        }

        List<?> items = (List<?>) msg.getContent();

        if (!items.isEmpty() && items.get(0) instanceof Message.ToolResult) {
            Message.ToolResult tr = (Message.ToolResult) items.get(0);
            obj.addProperty("role", "tool");
            obj.addProperty("content", tr.getContent());
            obj.addProperty("tool_call_id", tr.getTool_use_id());
            return obj;
        }

        List<ContentBlock> blocks = (List<ContentBlock>) items;
        boolean hasToolUse = blocks.stream().anyMatch(b -> "tool_use".equals(b.getType()));
        if (hasToolUse) {
            JsonArray toolCalls = new JsonArray();
            StringBuilder textContent = new StringBuilder();
            for (ContentBlock b : blocks) {
                if ("tool_use".equals(b.getType())) {
                    JsonObject tc = new JsonObject();
                    tc.addProperty("id", b.getId());
                    tc.addProperty("type", "function");
                    JsonObject func = new JsonObject();
                    func.addProperty("name", b.getName());
                    func.addProperty("arguments", gson.toJson(b.getInput()));
                    tc.add("function", func);
                    toolCalls.add(tc);
                } else if ("text".equals(b.getType()) && b.getText() != null && !b.getText().isEmpty()) {
                    textContent.append(b.getText());
                }
            }
            String text = textContent.toString();
            // 关键修改：如果有tool calls，content设为null，避免LLM混淆
            obj.add("content", text.isEmpty() ? null : gson.toJsonTree(text));
            obj.add("tool_calls", toolCalls);
        } else {
            StringBuilder sb = new StringBuilder();
            for (ContentBlock b : blocks) {
                if ("text".equals(b.getType())) sb.append(b.getText());
            }
            obj.addProperty("content", sb.toString());
        }

        return obj;
    }

    /**
     * 解析非流式响应
     */
    private Message parseResponse(String body) {
        JsonObject json = gson.fromJson(body, JsonObject.class);
        JsonObject choice = json.getAsJsonArray("choices").get(0).getAsJsonObject();
        JsonObject assistantMsg = choice.getAsJsonObject("message");

        List<ContentBlock> blocks = new ArrayList<>();

        if (assistantMsg.has("content") && !assistantMsg.get("content").isJsonNull()) {
            String text = assistantMsg.get("content").getAsString();
            if (!text.isEmpty()) {
                blocks.add(new ContentBlock("text", text));
            }
        }

        if (assistantMsg.has("tool_calls") && !assistantMsg.get("tool_calls").isJsonNull()) {
            for (JsonElement tcElem : assistantMsg.getAsJsonArray("tool_calls")) {
                JsonObject tc = tcElem.getAsJsonObject();
                String id = tc.get("id").getAsString();
                String name = tc.getAsJsonObject("function").get("name").getAsString();
                Object input = gson.fromJson(tc.getAsJsonObject("function").get("arguments"), Object.class);
                blocks.add(new ContentBlock("tool_use", id, name, input));
            }
        }

        Message result = new Message("assistant", blocks);
        System.out.println("[DEBUG] LLM 完整响应: " + gson.toJson(result));
        return result;
    }

    public static boolean hasToolCall(Message msg) {
        return !msg.extractToolCalls().isEmpty();
    }
}
