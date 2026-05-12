
package com.ops.agent;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

public class AgentServer {
    private static final int PORT = 35729;
    private static LlmClient llmClient;
    private static ShellExecutor shellExecutor;
    private static CommandSafety commandSafety;
    private static String systemPrompt;
    private static int maxLoops;
    private static boolean confirmDangerous;

    public static void start() throws IOException {
        // 加载配置
        Properties config = OpsAgent.loadConfig();
        String apiKey = config.getProperty("llm.api.key", "");
        String baseUrl = config.getProperty("llm.base.url", "https://api.openai.com/v1");
        String model = config.getProperty("llm.model", "gpt-4o");
        maxLoops = Integer.parseInt(config.getProperty("agent.max.loops", "20"));
        int shellTimeout = Integer.parseInt(config.getProperty("agent.shell.timeout", "120"));
        int maxOutputLen = Integer.parseInt(config.getProperty("agent.output.max.length", "30000"));
        confirmDangerous = Boolean.parseBoolean(config.getProperty("safety.confirm.dangerous", "true"));
        String gitBashPath = config.getProperty("git.bash.path", "");

        // 初始化组件（复用，不每次重建）
        llmClient = new LlmClient(apiKey, baseUrl, model);
        shellExecutor = new ShellExecutor(shellTimeout, maxOutputLen, gitBashPath);
        commandSafety = new CommandSafety();
        systemPrompt = OpsAgent.buildSystemPrompt();

        // 启动本地HTTP服务
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);

        // 流式执行接口
        server.createContext("/run", exchange -> {
            try {
                String query = exchange.getRequestURI().getQuery();
                Map<String, String> params = parseQuery(query);
                String task = URLDecoder.decode(params.getOrDefault("task", ""), StandardCharsets.UTF_8);
                System.out.println("[DEBUG] 收到请求，任务: " + task);

                if (task.isEmpty()) {
                    sendError(exchange, 400, "❌ 任务不能为空");
                    return;
                }

                // 用 chunked transfer 编码，边生成边输出
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                exchange.sendResponseHeaders(200, 0); // 0 = chunked 模式，HttpServer自动处理编码

                OutputStream os = exchange.getResponseBody();

                // 创建 AgentLoop，设置输出回调直接写 HTTP 响应
                // 服务模式无交互，关闭人工确认，直接执行
                AgentLoop loop = new AgentLoop(llmClient, shellExecutor, commandSafety,
                        systemPrompt, maxLoops, false, null);

                loop.setOutputCallback(text -> {
                    try {
                        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                        os.write(bytes);
                        os.flush(); // 关键：立刻flush，客户端才能实时看到
                    } catch (IOException e) {
                        // 客户端断开了，忽略
                    }
                });

                // 执行
                loop.run(task, new ArrayList<>());
                System.out.println("[DEBUG] 任务执行完成，关闭HTTP连接");
                os.flush();
                os.close();

            } catch (Exception e) {
                try {
                    sendError(exchange, 500, "❌ 执行出错：" + e.getMessage());
                } catch (Exception ignored) {}
            }
        });

        // 健康检查
        server.createContext("/health", exchange -> {
            String res = "ok";
            exchange.sendResponseHeaders(200, res.getBytes(StandardCharsets.UTF_8).length);
            exchange.getResponseBody().write(res.getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });

        server.setExecutor(null);
        server.start();
        System.out.println("✅ Agent 后台服务已启动（流式模式），端口：" + PORT);
    }

    private static void sendError(HttpExchange exchange, int code, String message) throws IOException {
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> params = new HashMap<>();
        if (query == null) return params;
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            String[] keyValue = pair.split("=", 2);
            if (keyValue.length == 2) {
                params.put(keyValue[0], keyValue[1]);
            }
        }
        return params;
    }

    public static boolean isRunning() {
        try {
            java.net.Socket socket = new java.net.Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", PORT), 500);
            socket.close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
