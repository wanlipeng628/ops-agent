package com.ops.agent;

import com.ops.agent.model.RiskLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 命令安全检查
 * 对 shell 命令进行风险分级：
 *   SAFE      - 只读操作，可直接执行（ls, cat, grep 等）
 *   WARNING   - 有副作用但可控，需一次确认（apt-get install, systemctl restart）
 *   DANGEROUS - 不可逆操作，需二次确认（rm -rf, mkfs, dd, kill -9）
 */
public class CommandSafety {

    // ===== 危险命令：不可逆，需二次确认 =====
    private static final Pattern[] DANGEROUS_PATTERNS = {
            Pattern.compile("\\brm\\s+(-[a-zA-Z]*f[a-zA-Z]*|--force)"),       // rm -rf
            Pattern.compile("\\bmkfs\\b"),                                       // 格式化
            Pattern.compile("\\bdd\\s+"),                                        // 磁盘写入
            Pattern.compile("\\bkill\\s+(-9\\s+|--signal\\s+9|\\s+-KILL)"),     // 强杀进程
            Pattern.compile("\\bkillall\\s+(-9\\s+|--signal\\s+9|\\s+-KILL)"),  // 强杀所有
            Pattern.compile("\\bshutdown\\b"),                                   // 关机
            Pattern.compile("\\breboot\\b"),                                     // 重启
            Pattern.compile("\\bhalt\\b"),                                       // 停机
            Pattern.compile("\\bpoweroff\\b"),                                   // 断电
            Pattern.compile("\\binit\\s+[06]"),                                  // 切换运行级别
            Pattern.compile("\\bformat\\b", Pattern.CASE_INSENSITIVE),          // 格式化
            Pattern.compile("\\b(fdisk|parted|gdisk)\\b"),                       // 分区操作
            Pattern.compile(">(>?)\\s*/dev/sd"),                                 // 写磁盘设备
            Pattern.compile("\\bchmod\\s+([0-7]*7[0-7]*|[0-7]*77)"),            // chmod 777
            Pattern.compile("\\bchown\\b.*\\broot\\b"),                          // chown root
            Pattern.compile("\\biptables\\s+-F"),                                // 清空防火墙
            Pattern.compile("\\bcrontab\\s+-r"),                                 // 删除所有定时任务
    };

    // ===== 警告命令：有副作用，需一次确认 =====
    private static final Pattern[] WARNING_PATTERNS = {
            Pattern.compile("\\bapt(-get)?\\s+install\\b"),           // 安装包
            Pattern.compile("\\byum\\s+install\\b"),                  // 安装包
            Pattern.compile("\\bpip\\s+install\\b"),                  // 安装 Python 包
            Pattern.compile("\\bnpm\\s+install\\b"),                  // 安装 Node 包
            Pattern.compile("\\bsystemctl\\s+(start|stop|restart|enable|disable)\\b"), // 服务管理
            Pattern.compile("\\bservice\\s+\\w+\\s+(start|stop|restart)\\b"),           // 服务管理
            Pattern.compile("\\brm\\b"),                               // 任何删除操作
            Pattern.compile("\\bmv\\b"),                               // 移动/重命名
            Pattern.compile("\\bcp\\b"),                               // 复制
            Pattern.compile("\\bkill\\b"),                             // 杀进程
            Pattern.compile("\\bkillall\\b"),                          // 杀所有
            Pattern.compile("\\buser(add|del|mod)\\b"),                // 用户管理
            Pattern.compile("\\bgroup(add|del|mod)\\b"),               // 组管理
            Pattern.compile("\\bdocker\\s+(rm|rmi)\\b"),               // 删容器/镜像
            Pattern.compile("\\bchmod\\b"),                            // 改权限
            Pattern.compile("\\bchown\\b"),                            // 改属主
            Pattern.compile("\\bcrontab\\b"),                          // 定时任务
            Pattern.compile("\\bmkdir\\b"),                            // 建目录
            Pattern.compile("\\becho\\b.*>"),                          // 写文件
            Pattern.compile("\\bsed\\s+-i\\b"),                       // 原地修改
            Pattern.compile("\\bcurl\\b.*\\|.*\\b(bash|sh)\\b"),      // 管道执行远程脚本
            Pattern.compile("\\bwget\\b.*\\|.*\\b(bash|sh)\\b"),      // 管道执行远程脚本
    };

    // ===== 安全命令：只读，可直接执行 =====
    private static final Pattern[] SAFE_PATTERNS = {
            Pattern.compile("\\bls\\b"),
            Pattern.compile("\\bcat\\b"),
            Pattern.compile("\\bhead\\b"),
            Pattern.compile("\\btail\\b"),
            Pattern.compile("\\bgrep\\b"),
            Pattern.compile("\\bfind\\b"),
            Pattern.compile("\\bps\\b"),
            Pattern.compile("\\btop\\b(?!\\s+)"),
            Pattern.compile("\\bhtop\\b"),
            Pattern.compile("\\bdf\\b"),
            Pattern.compile("\\bdu\\b"),
            Pattern.compile("\\bfree\\b"),
            Pattern.compile("\\buname\\b"),
            Pattern.compile("\\bwhoami\\b"),
            Pattern.compile("\\bpwd\\b"),
            Pattern.compile("\\bwc\\b"),
            Pattern.compile("\\bsort\\b"),
            Pattern.compile("\\bawk\\b"),
            Pattern.compile("\\bsed\\b(?!\\s+-i)"),  // sed 非原地修改
            Pattern.compile("\\bwhich\\b"),
            Pattern.compile("\\bwhereis\\b"),
            Pattern.compile("\\bstat\\b"),
            Pattern.compile("\\bfile\\b"),
            Pattern.compile("\\bnetstat\\b"),
            Pattern.compile("\\bss\\b"),
            Pattern.compile("\\bping\\b"),
            Pattern.compile("\\bcurl\\b(?!.*\\|.*sh)"),  // curl 非管道执行
            Pattern.compile("\\bwget\\b(?!.*\\|.*sh)"),   // wget 非管道执行
            Pattern.compile("\\bdocker\\s+(ps|images|logs|inspect|exec)\\b"),  // docker 只读
            Pattern.compile("\\bsystemctl\\s+(status|list)\\b"),               // 服务只读
    };

    /**
     * 对命令进行风险分级
     */
    public RiskLevel assess(String command) {
        String cmd = command.trim();

        // 1. 先检查危险等级（最高优先级）
        for (Pattern p : DANGEROUS_PATTERNS) {
            if (p.matcher(cmd).find()) {
                return RiskLevel.DANGEROUS;
            }
        }

        // 2. 检查警告等级
        for (Pattern p : WARNING_PATTERNS) {
            if (p.matcher(cmd).find()) {
                return RiskLevel.WARNING;
            }
        }

        // 3. 检查是否匹配安全命令
        for (Pattern p : SAFE_PATTERNS) {
            if (p.matcher(cmd).find()) {
                return RiskLevel.SAFE;
            }
        }

        // 4. 未匹配任何已知模式，默认警告
        return RiskLevel.WARNING;
    }

    /**
     * 获取命令的风险说明
     */
    public String getRiskExplanation(String command, RiskLevel level) {
        switch (level) {
            case DANGEROUS:
                return "⚠ 此命令可能造成不可逆操作（删除数据、关机、格式化等），请仔细确认！";
            case WARNING:
                return "⚡ 此命令会修改系统状态，请确认后再执行。";
            case SAFE:
                return "";
            default:
                return "";
        }
    }
}
