package com.ops.agent.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 对话消息
 */
public class Message {
    private String role;
    private Object content; // String 或 List<ContentBlock>

    public Message(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public Message(String role, List<?> content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() { return role; }
    public Object getContent() { return content; }

    /**
     * 从消息中提取纯文本（用于展示最终回复）
     */
    @SuppressWarnings("unchecked")
    public String extractText() {
        if (content instanceof String) {
            return (String) content;
        }
        List<ContentBlock> blocks = (List<ContentBlock>) content;
        StringBuilder sb = new StringBuilder();
        for (ContentBlock b : blocks) {
            if ("text".equals(b.getType())) {
                sb.append(b.getText());
            }
        }
        return sb.toString();
    }

    /**
     * 从消息中提取所有工具调用
     */
    @SuppressWarnings("unchecked")
    public List<ToolCall> extractToolCalls() {
        List<ToolCall> calls = new ArrayList<>();
        if (content instanceof String) return calls;
        List<ContentBlock> blocks = (List<ContentBlock>) content;
        for (ContentBlock b : blocks) {
            if ("tool_use".equals(b.getType())) {
                calls.add(new ToolCall(b.getId(), b.getName(), b.getInput()));
            }
        }
        return calls;
    }

    /**
     * 内容块：文本 或 工具调用
     */
    public static class ContentBlock {
        private String type;
        private String text;
        private String id;
        private String name;
        private Object input;

        // 文本块
        public ContentBlock(String type, String text) {
            this.type = type;
            this.text = text;
        }

        // 工具调用块
        public ContentBlock(String type, String id, String name, Object input) {
            this.type = type;
            this.id = id;
            this.name = name;
            this.input = input;
        }

        public String getType() { return type; }
        public String getText() { return text; }
        public String getId() { return id; }
        public String getName() { return name; }
        public Object getInput() { return input; }
    }

    /**
     * 工具结果块
     */
    public static class ToolResult {
        private String type = "tool_result";
        private String tool_use_id;
        private String content;

        public ToolResult(String tool_use_id, String content) {
            this.tool_use_id = tool_use_id;
            this.content = content;
        }

        public String getType() { return type; }
        public String getTool_use_id() { return tool_use_id; }
        public String getContent() { return content; }
    }
}
