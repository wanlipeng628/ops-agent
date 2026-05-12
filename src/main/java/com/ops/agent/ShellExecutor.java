package com.ops.agent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Shell 命令执行器
 * 安全执行：超时中断 + 输出截断
 */
public class ShellExecutor {

    private final int timeoutSeconds;
    private final int maxOutputLength;
    private final String gitBashPath; // 可选的Git Bash路径配置

    public ShellExecutor(int timeoutSeconds, int maxOutputLength) {
        this(timeoutSeconds, maxOutputLength, null);
    }

    public ShellExecutor(int timeoutSeconds, int maxOutputLength, String gitBashPath) {
        this.timeoutSeconds = timeoutSeconds;
        this.maxOutputLength = maxOutputLength;
        this.gitBashPath = gitBashPath;
    }

    /**
     * 执行 shell 命令，返回输出
     * Windows 上优先用 Git Bash，回退到 PowerShell，再回退到 cmd
     */
    public String execute(String command) {
        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");

            ProcessBuilder pb;
            if (isWindows) {
                // Windows 上强制用确定的Git Bash路径
                String gitBash = "D:\\SOFT\\Git\\bin\\bash.exe";
                if (new java.io.File(gitBash).exists()) {
                    pb = new ProcessBuilder(gitBash, "-c", command);
                    Map<String, String> env = pb.environment();
                    env.put("LANG", "zh_CN.UTF-8");
                    env.put("LC_ALL", "zh_CN.UTF-8");
                } else {
                    // 回退到 PowerShell，并且把 && 替换成分号 ;
                    String psCommand = command.replace(" && ", " ; ").replace("&&", ";");
                    pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", psCommand);
                    // PowerShell 输出 UTF-8
                    Map<String, String> env = pb.environment();
                    env.put("LANG", "zh_CN.UTF-8");
                }
            } else {
                pb = new ProcessBuilder("bash", "-c", command);
            }
            pb.redirectErrorStream(true);

            Process process = pb.start();

            // 强制用 UTF-8 读取输出，解决乱码
            String output;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), Charset.forName("UTF-8")))) {
                output = reader.lines().collect(Collectors.joining("\n"));
            }

            // 等待进程完成，带超时
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "(timeout after " + timeoutSeconds + "s, process killed)\n" +
                       truncate(output);
            }

            int exitCode = process.exitValue();
            String result = output.isEmpty() ? "(no output)" : output;
            if (exitCode != 0) {
                result = "(exit code: " + exitCode + ")\n" + result;
            }

            return truncate(result);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "(execution interrupted)";
        } catch (Exception e) {
            return "(execution error: " + e.getMessage() + ")";
        }
    }

    /**
     * 查找 Git Bash 路径
     */
    private String findGitBash() {
        // 常见 Git Bash 安装路径
        String[] candidates = {
            "C:\\Program Files\\Git\\bin\\bash.exe",
            "C:\\Program Files (x86)\\Git\\bin\\bash.exe",
            System.getenv("ProgramFiles") + "\\Git\\bin\\bash.exe",
            System.getenv("ProgramFiles(x86)") + "\\Git\\bin\\bash.exe",
            System.getenv("LOCALAPPDATA") + "\\Programs\\Git\\bin\\bash.exe",
        };
        for (String path : candidates) {
            if (path != null && new java.io.File(path).exists()) {
                return path;
            }
        }
        return null;
    }

    /**
     * 截断过长输出
     */
    private String truncate(String output) {
        if (output.length() <= maxOutputLength) {
            return output;
        }
        int half = maxOutputLength / 2;
        return output.substring(0, half) +
                "\n\n... (truncated " + (output.length() - maxOutputLength) + " chars) ...\n\n" +
                output.substring(output.length() - half);
    }
}
