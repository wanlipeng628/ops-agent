package com.ops.agent;

import com.ops.agent.model.Message;
import com.ops.agent.model.Message.ContentBlock;
import com.ops.agent.model.Message.ToolResult;
import com.ops.agent.model.RiskLevel;
import com.ops.agent.model.ToolCall;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.function.Consumer;

/**
 * Agent 核心循环
 *
 * 支持两种模式：
 * 1. 交互模式：输出到 System.out，需要 Scanner 确认危险命令
 * 2. 服务模式：输出到 callback，跳过确认（后台服务不需要交互确认）
 */
public class AgentLoop {

    private final LlmClient llm;
    private final ShellExecutor shell;
    private final CommandSafety safety;
    private final String systemPrompt;
    private final int maxLoops;
    private final boolean confirmDangerous;
    private final Scanner scanner;
    private final com.google.gson.Gson gson = new com.google.gson.Gson();

    /** 输出回调：服务模式下用这个把内容实时推给HTTP响应 */
    private Consumer<String> outputCallback;

    public AgentLoop(LlmClient llm, ShellExecutor shell, CommandSafety safety,
                     String systemPrompt, int maxLoops, boolean confirmDangerous, Scanner scanner) {
        this.llm = llm;
        this.shell = shell;
        this.safety = safety;
        this.systemPrompt = systemPrompt;
        this.maxLoops = maxLoops;
        this.confirmDangerous = confirmDangerous;
        this.scanner = scanner;
    }

    /**
     * 设置输出回调（服务模式下使用）
     */
    public void setOutputCallback(Consumer<String> callback) {
        this.outputCallback = callback;
    }

    /**
     * 统一输出：有回调走回调，没有走System.out
     */
    private void emit(String text) {
        if (outputCallback != null) {
            outputCallback.accept(text);
        } else {
            System.out.print(text);
        }
    }

    /**
     * 执行一轮完整对话
     */
    public String run(String prompt, List<Message> history) throws IOException {
        System.out.println("[DEBUG] AgentLoop.run 开始，prompt: " + prompt);
        history.add(new Message("user", prompt));

        int loops = 0;
        while (loops < maxLoops) {
            loops++;
            System.out.println("[DEBUG] AgentLoop 第 " + loops + " 轮循环，当前历史长度: " + history.size());
            // 打印当前history的最后两条，方便看
            for (int i = Math.max(0, history.size()-2); i < history.size(); i++) {
                System.out.println("[DEBUG] History[" + i + "]: " + gson.toJson(history.get(i)));
            }

            // 1. 调用 LLM（流式）
            Message assistantMsg;
            if (outputCallback != null) {
                // 服务模式：流式输出文本，用户能实时看到
                assistantMsg = llm.chatStream(systemPrompt, history, text -> emit(text));
            } else {
                // 交互模式：非流式，等完整结果
                assistantMsg = llm.chat(systemPrompt, history);
            }

            // 2. 提取文本和工具调用
            String textContent = assistantMsg.extractText();
            List<ToolCall> toolCalls = assistantMsg.extractToolCalls();

            // 3. 将助手消息加入历史
            history.add(assistantMsg);

            // 4. 没有工具调用 → 结束
            if (toolCalls.isEmpty()) {
                emit("\n");
                return textContent;
            }

            // 流式模式下文本已经实时输出了，加个换行
            if (!textContent.isEmpty() && outputCallback != null) {
                emit("\n\n");
            }

            // 5. 执行工具调用
            List<ToolResult> results = new ArrayList<>();
            for (ToolCall tc : toolCalls) {
                String command = tc.getCommand();

                // 安全检查
                RiskLevel risk = safety.assess(command);
                String color = risk.getColor();
                String label = risk.getLabel();
                emit(color + "  $ [" + label + "] " + command + "\u001B[0m\n");

                String riskExpl = safety.getRiskExplanation(command, risk);
                if (!riskExpl.isEmpty()) {
                    emit(riskExpl + "\n");
                }

                // 确认机制（只在交互模式下生效，服务模式跳过）
                if (confirmDangerous && risk != RiskLevel.SAFE && scanner != null) {
                    boolean confirmed = confirmExecution(command, risk);
                    if (!confirmed) {
                        results.add(new ToolResult(tc.getId(), "(user skipped this command)"));
                        emit("\u001B[33m  ⏭ 已跳过\u001B[0m\n");
                        continue;
                    }
                }

                // 执行命令
                emit("\u001B[90m");
                String output = shell.execute(command);
                emit(output + "\u001B[0m\n");
                results.add(new ToolResult(tc.getId(), output));
            }

            // 6. 将工具结果加入历史
            for (ToolResult tr : results) {
                List<ToolResult> singleResult = new ArrayList<>();
                singleResult.add(tr);
                history.add(new Message("tool", singleResult));
            }
        }

        System.out.println("[DEBUG] AgentLoop.run 结束");
        return "(reached max loops " + maxLoops + ", task may be incomplete)";
    }

    /**
     * 用户确认是否执行命令（仅交互模式）
     */
    private boolean confirmExecution(String command, RiskLevel risk) {
        if (scanner == null) {
            // 服务模式无交互，默认直接执行
            return true;
        }
        if (risk == RiskLevel.DANGEROUS) {
            System.out.print("\u001B[31m  ▶ 二次确认！输入 YES 执行，其他任何输入跳过: \u001B[0m");
        } else {
            System.out.print("\u001B[33m  ▶ 输入 y 执行，n 跳过: \u001B[0m");
        }
        String input = scanner.nextLine().trim();
        if (risk == RiskLevel.DANGEROUS) {
            return "YES".equals(input);
        } else {
            return "y".equalsIgnoreCase(input) || "yes".equalsIgnoreCase(input);
        }
    }
}
