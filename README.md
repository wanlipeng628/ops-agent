# OpsAgent - 服务器运维 AI Agent

类阿里云 Workbench AI Agent 的服务器运维助手。用自然语言描述运维任务，Agent 自动拆解为 shell 命令并执行。

## 核心架构

```
用户自然语言 → LLM 理解意图 → 生成 shell 命令 → 安全检查 → 用户确认 → 执行 → 读取输出 → 决定下一步 → 循环
```

就是所有 Agent 的那个 `while True` 循环，加了安全层。

## 安全特性

| 风险等级 | 行为 | 示例 |
|---------|------|------|
| 🟢 安全 | 直接执行 | `ls`, `cat`, `grep`, `df -h` |
| 🟡 警告 | 一次确认 | `apt-get install`, `systemctl restart`, `rm` |
| 🔴 危险 | 二次确认（输入 YES） | `rm -rf`, `mkfs`, `kill -9`, `shutdown` |

其他安全机制：
- 命令执行超时自动中断（默认 120 秒）
- 输出过长自动截断（默认 30000 字符）
- 对话轮次上限（默认 20 轮，防止无限循环）

## 快速开始

### 1. 前置要求

- JDK 11+
- Maven 3.6+
- 一个 LLM API Key（支持 OpenAI 兼容接口）

### 2. 配置

复制本地配置文件并填入你的 API Key：

```bash
# 编辑 src/main/resources/config.local.properties
llm.api.key=sk-your-key-here
llm.base.url=https://api.openai.com/v1
llm.model=gpt-4o
```

支持的 LLM 提供商（都是 OpenAI 兼容接口）：

| 提供商 | base_url | model |
|-------|----------|-------|
| OpenAI | https://api.openai.com/v1 | gpt-4o |
| DeepSeek | https://api.deepseek.com/v1 | deepseek-chat |
| 通义千问 | https://dashscope.aliyuncs.com/compatible-mode/v1 | qwen-plus |
| Groq | https://api.groq.com/openai/v1 | llama-3.3-70b-versatile |
| 本地 Ollama | http://localhost:11434/v1 | your-model-name |

也可以通过环境变量配置：
```bash
export LLM_API_KEY=sk-xxx
export LLM_BASE_URL=https://api.deepseek.com/v1
export LLM_MODEL=deepseek-chat
```

### 3. 编译运行

```bash
# 编译打包
mvn package

# 交互模式
java -Dfile.encoding=UTF-8 -jar target/ops-agent-1.0-SNAPSHOT.jar

# 单次执行模式
java -Dfile.encoding=UTF-8 -jar target/ops-agent-1.0-SNAPSHOT.jar "帮我检查磁盘使用情况"
```

### 4. 使用示例

```
ops> 帮我检查这台服务器的CPU和内存使用情况
  $ [安全] top -bn1 | head -20
  (输出...)
  $ [安全] free -m
  (输出...)
  你的服务器当前 CPU 使用率约 15%，内存 4G 总量已用 3.2G (80%)，建议关注内存使用...

ops> 安装 nginx
  $ [警告] apt-get update
  ⚡ 此命令会修改系统状态，请确认后再执行。
  ▶ 输入 y 执行，n 跳过: y
  (输出...)
  $ [警告] apt-get install -y nginx
  ⚡ 此命令会修改系统状态，请确认后再执行。
  ▶ 输入 y 执行，n 跳过: y
  (输出...)
  Nginx 已安装完成，可以使用 `systemctl status nginx` 检查状态。
```

## 交互命令

| 命令 | 作用 |
|------|------|
| `/help` | 显示帮助 |
| `/history` | 查看对话历史长度 |
| `/clear` | 清空对话历史 |
| `/safety` | 切换安全确认模式 |
| `/model` | 显示当前模型 |
| `/exit` | 退出 |

## 项目结构

```
ops-agent/
├── pom.xml                          # Maven 配置
├── src/main/java/com/ops/agent/
│   ├── OpsAgent.java                # 主入口 + REPL
│   ├── AgentLoop.java               # Agent 核心循环
│   ├── LlmClient.java              # LLM API 客户端（OpenAI 兼容）
│   ├── ShellExecutor.java          # Shell 命令执行器（超时+截断）
│   ├── CommandSafety.java          # 命令风险分级
│   └── model/
│       ├── Message.java            # 消息模型
│       ├── ToolCall.java           # 工具调用模型
│       └── RiskLevel.java          # 风险等级枚举
└── src/main/resources/
    ├── config.properties           # 默认配置
    └── config.local.properties     # 本地配置（不提交 git）
```

## 核心代码行数

| 文件 | 行数 | 职责 |
|------|------|------|
| AgentLoop.java | ~120 | Agent 循环（这项目的灵魂） |
| LlmClient.java | ~200 | LLM 通信 |
| CommandSafety.java | ~130 | 安全检查 |
| ShellExecutor.java | ~70 | 命令执行 |
| OpsAgent.java | ~200 | 入口和配置 |

核心循环只有 120 行，和 v0_bash_agent.py 那个 50 行的骨架做的是同一件事。

## 后续迭代方向

- [ ] **Web 终端**：Spring Boot + WebSocket + xterm.js
- [ ] **云 API 集成**：阿里云/腾讯云 SDK 查实例信息
- [ ] **命令白名单模式**：只允许预定义的安全命令集
- [ ] **操作审计日志**：记录所有执行的命令和结果
- [ ] **多服务器管理**：Agent 同时管理多台服务器
- [ ] **回滚机制**：执行前自动备份配置文件

## License

MIT
