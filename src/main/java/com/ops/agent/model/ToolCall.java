package com.ops.agent.model;

import java.util.Map;

/**
 * 工具调用
 */
public class ToolCall {
    private final String id;
    private final String name;
    private final Object input;

    public ToolCall(String id, String name, Object input) {
        this.id = id;
        this.name = name;
        this.input = input;
    }

    public String getId() { return id; }
    public String getName() { return name; }

    @SuppressWarnings("unchecked")
    public String getCommand() {
        // Gson 解析 JSON object 时通常返回 LinkedHashMap
        if (input instanceof Map) {
            Object cmd = ((Map<String, Object>) input).get("command");
            return cmd != null ? cmd.toString() : "";
        }
        // 有些 LLM 返回的 arguments 是原始 JSON 字符串，需要手动解析
        if (input instanceof String) {
            String raw = ((String) input).trim();
            if (raw.startsWith("{")) {
                try {
                    com.google.gson.Gson gson = new com.google.gson.Gson();
                    Map<String, Object> map = gson.fromJson(raw, Map.class);
                    Object cmd = map.get("command");
                    return cmd != null ? cmd.toString() : raw;
                } catch (Exception e) {
                    return raw;
                }
            }
            return raw;
        }
        // Double 等数字类型
        if (input instanceof Number) {
            return input.toString();
        }
        return input.toString();
    }
}
