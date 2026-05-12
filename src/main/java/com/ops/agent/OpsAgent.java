package com.ops.agent;

import com.ops.agent.model.Message;

import java.io.*;
import java.util.*;

/**
 * OpsAgent - 服务器运维 AI Agent
 *
 * 交互式 REPL 入口
 * 用法：
 *   java -jar ops-agent.jar                    # 交互模式
 *   java -jar ops-agent.jar "帮我检查CPU使用率"  # 单次执行模式
 */
public class OpsAgent {

    private static final String BANNER =
            "\n\u001B[36m" +
            "  ╔═══════════════════════════════════════╗\n" +
            "  ║       OpsAgent v1.0                   ║\n" +
            "  ║   Server Ops AI Agent                 ║\n" +
            "  ║   \"Bash + Safety = Production Agent\"  ║\n" +
            "  ╚═══════════════════════════════════════╝\n" +
            "\u001B[0m";

    private static final String HELP_TEXT =
            "\u001B[33m命令:\u001B[0m\n" +
            "  /help        显示帮助\n" +
            "  /history     查看对话历史长度\n" +
            "  /clear       清空对话历史\n" +
            "  /safety      切换安全确认模式\n" +
            "  /model       显示当前模型\n" +
            "  /exit        退出\n" +
            "\u001B[33m提示:\u001B[0m\n" +
            "  直接输入自然语言描述运维任务，Agent 会自动拆解并执行\n" +
            "  例: \"帮我检查这台服务器的磁盘使用情况\"";

    public static void main(String[] args) {
        // 修复 Windows 终端编码
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            try {
                ProcessBuilder pb = new ProcessBuilder("cmd.exe", "/c", "chcp", "65001");
                pb.inheritIO().start().waitFor();
            } catch (Exception ignored) {}
            System.setProperty("file.encoding", "UTF-8");
        }

        // ========== 后台服务模式 ==========
        if (args.length > 0 && "--server".equals(args[0])) {
            try {
                if (AgentServer.isRunning()) {
                    System.out.println("⚠️ Agent服务已经在运行，无需重复启动");
                    return;
                }
                AgentServer.start();
                // 阻塞保持服务运行
                Thread.currentThread().join();
                return;
            } catch (Exception e) {
                System.err.println("❌ 服务启动失败：" + e.getMessage());
                e.printStackTrace();
                return;
            }
        }

        // 加载配置
        Properties config = loadConfig();
        String apiKey = config.getProperty("llm.api.key", "");
        String baseUrl = config.getProperty("llm.base.url", "https://api.openai.com/v1");
        String model = config.getProperty("llm.model", "gpt-4o");
        int maxLoops = Integer.parseInt(config.getProperty("agent.max.loops", "20"));
        int shellTimeout = Integer.parseInt(config.getProperty("agent.shell.timeout", "120"));
        int maxOutputLen = Integer.parseInt(config.getProperty("agent.output.max.length", "30000"));
        boolean confirmDangerous = Boolean.parseBoolean(config.getProperty("safety.confirm.dangerous", "true"));
        String gitBashPath = config.getProperty("git.bash.path", ""); // Git Bash路径

        // 校验 API Key
        if (apiKey.isEmpty() || "your-api-key-here".equals(apiKey)) {
            System.err.println("\u001B[31m错误: 请在 config.local.properties 中设置 llm.api.key\u001B[0m");
            System.err.println("文件位置: src/main/resources/config.local.properties");
            System.exit(1);
        }

        // 初始化组件
        LlmClient llmClient = new LlmClient(apiKey, baseUrl, model);
        ShellExecutor shellExecutor = new ShellExecutor(shellTimeout, maxOutputLen, gitBashPath);
        CommandSafety commandSafety = new CommandSafety();
        String systemPrompt = buildSystemPrompt();

        Scanner scanner = new Scanner(System.in);

        // 单次执行模式
        if (args.length > 0) {
            String task = String.join(" ", args);
            AgentLoop loop = new AgentLoop(llmClient, shellExecutor, commandSafety,
                    systemPrompt, maxLoops, confirmDangerous, scanner);
            try {
                String result = loop.run(task, new ArrayList<>());
                System.out.println(result);
            } catch (Exception e) {
                System.err.println("执行失败: " + e.getMessage());
            }
            return;
        }

        // 交互模式
        System.out.println(BANNER);
        System.out.println("  模型: " + model);
        System.out.println("  接口: " + baseUrl);
        System.out.println("  安全确认: " + (confirmDangerous ? "开启" : "关闭"));
        System.out.println("  输入 /help 查看帮助，/exit 退出\n");

        List<Message> history = new ArrayList<>();

        while (true) {
            System.out.print("\u001B[32mops> \u001B[0m");
            String input;
            try {
                input = scanner.nextLine().trim();
            } catch (NoSuchElementException | IllegalStateException e) {
                break;
            }

            if (input.isEmpty()) continue;
            if (input.equals("/exit") || input.equals("/quit") || input.equals("q")) break;

            // 内置命令
            switch (input) {
                case "/help":
                    System.out.println(HELP_TEXT);
                    continue;
                case "/history":
                    System.out.println("当前对话历史: " + history.size() + " 条消息");
                    continue;
                case "/clear":
                    history.clear();
                    System.out.println("\u001B[33m对话历史已清空\u001B[0m");
                    continue;
                case "/safety":
                    confirmDangerous = !confirmDangerous;
                    System.out.println("安全确认: " + (confirmDangerous ? "\u001B[32m开启\u001B[0m" : "\u001B[31m关闭\u001B[0m"));
                    continue;
                case "/model":
                    System.out.println("当前模型: " + model);
                    continue;
            }

            // 执行 Agent 循环
            AgentLoop loop = new AgentLoop(llmClient, shellExecutor, commandSafety,
                    systemPrompt, maxLoops, confirmDangerous, scanner);
            try {
                String result = loop.run(input, history);
                System.out.println("\n\u001B[36m" + result + "\u001B[0m");
            } catch (Exception e) {
                System.err.println("\u001B[31m执行失败: " + e.getMessage() + "\u001B[0m");
                e.printStackTrace();
            }
        }

        System.out.println("\u001B[33mBye!\u001B[0m");
    }

    /**
     * 构建 System Prompt
     */
    public static String buildSystemPrompt() {
        String os = System.getProperty("os.name");
        String user = System.getProperty("user.name");
        String dir = System.getProperty("user.dir");
        boolean isWindows = os.toLowerCase().contains("win");

        StringBuilder sb = new StringBuilder();
        sb.append("You are an expert server operations assistant.\n");
        sb.append("OS: ").append(os).append("\n");
        sb.append("Current user: ").append(user).append("\n");
        sb.append("Working directory: ").append(dir).append("\n\n");

        if (isWindows) {
            sb.append("IMPORTANT: You are on WINDOWS. The shell is Git Bash (Unix-like).\n");
            sb.append("Use these Windows-compatible commands:\n");
            sb.append("- List files: ls, ls -la (NOT dir)\n");
            sb.append("- Read files: cat, head, tail, grep\n");
            sb.append("- Find files: find . -name '*.txt'\n");
            sb.append("- System info: systeminfo, tasklist, wmic logicaldisk get size,freespace,caption\n");
            sb.append("- Process info: tasklist, tasklist /FI \"IMAGENAME eq java.exe\"\n");
            sb.append("- Disk info: df -h, or wmic logicaldisk get size,freespace,caption\n");
            sb.append("- Network: netstat -an, ipconfig\n");
            sb.append("- Write files: echo 'content' > file, or cat << 'EOF' > file\n");
            sb.append("- Environment: echo $PATH, env\n");
            sb.append("- Paths use forward slashes: /c/Users/... or ./relative\n\n");
        } else {
            sb.append("Use standard Linux bash commands:\n");
            sb.append("- Read files: cat, head, tail, grep, find, ls, wc -l\n");
            sb.append("- Write files: echo 'content' > file, sed -i\n");
            sb.append("- System info: top -bn1, df -h, free -m, ps aux, netstat -tlnp, uname -a\n\n");
        }

        sb.append("Rules:\n");
        sb.append("- Prefer executing commands over long explanations. Act first, explain briefly after.\n");
        sb.append("- For complex tasks, break them into steps and execute one command at a time.\n");
        sb.append("- Always check before making changes. For example, check disk space before installing software.\n");
        sb.append("- Respond in the same language as the user's input.\n");
        sb.append("- If a command fails, analyze the error and try an alternative approach.\n");
        sb.append("- Keep explanations concise. Focus on action and results.\n");

        return sb.toString();
    }

    /**
     * 加载配置：优先 config.local.properties，回退到 config.properties
     */
    public static Properties loadConfig() {
        Properties config = new Properties();

        // 先加载默认配置：优先当前目录，再classpath
        try (InputStream is = new FileInputStream(new File("config.properties"))) {
            config.load(is);
        } catch (IOException e) {
            try (InputStream is = OpsAgent.class.getResourceAsStream("/config.properties")) {
                if (is != null) config.load(is);
            } catch (IOException ex) {
                System.err.println("Warning: cannot load config.properties");
            }
        }

        // 再加载本地配置（覆盖默认值）：优先当前目录，再classpath
        try (InputStream is = new FileInputStream(new File("config.local.properties"))) {
            config.load(is);
        } catch (IOException e) {
            try (InputStream is = OpsAgent.class.getResourceAsStream("/config.local.properties")) {
                if (is != null) config.load(is);
            } catch (IOException ex) {
                // 没有本地配置也正常
            }
        }

        // 环境变量覆盖（方便 Docker 部署）
        overrideFromEnv(config, "LLM_API_KEY", "llm.api.key");
        overrideFromEnv(config, "LLM_BASE_URL", "llm.base.url");
        overrideFromEnv(config, "LLM_MODEL", "llm.model");

        return config;
    }

    private static void overrideFromEnv(Properties config, String envKey, String propKey) {
        String value = System.getenv(envKey);
        if (value != null && !value.isEmpty()) {
            config.setProperty(propKey, value);
        }
    }
}
