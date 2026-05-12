print("\x1b[32m✅ Agent 钩子已加载（流式模式）\x1b[0m")
local AGENT_API = "http://127.0.0.1:35729/run"

-- URL编码函数
local function url_encode(str)
    if str then
        str = string.gsub(str, "\n", "\r\n")
        str = string.gsub(str, "([^%w %-%_%.%~])", function(c)
            return string.format("%%%02X", string.byte(c))
        end)
        str = string.gsub(str, " ", "+")
    end
    return str
end

-- 命令白名单
local WHITELIST = {
    "cd ", "dir", "ls", "git ", "python ", "java ", "npm ", "yarn ", "pnpm ",
    "ping ", "ipconfig", "netstat", "tasklist", "taskkill", "mvn ", "gradle ",
    "docker ", "kubectl ", "curl ", "wget ", "start ", "del ", "rm ", "mkdir ",
    "rmdir", "move ", "copy ", "xcopy", "chmod", "chown", "ssh ", "scp ",
    "tracert", "nslookup", "explorer", "notepad", "cmd ", "powershell",
    "code ", "idea ", "pycharm", "javac ", "jar ", "pip ", "conda",
    "node ", "npx ", "tsc ", "ng ", "vue ", "find ", "grep ", "cat ",
    "head ", "tail ", "wc ", "awk ", "sed ", "sort ", "uniq ", "diff ",
    "tar ", "zip ", "unzip ", "7z ", "type ", "more ", "less ", "vim ",
    "nano ", "emacs ", "open ", "cls", "clear", "exit", "help", "ver",
    "systeminfo", "whoami", "hostname", "set ", "echo ", "path ",
    "where ", "which ", "fdisk", "format", "chkdsk", "sfc ", "dism ",
    "reg ", "sc ", "net ", "wmic", "msiexec", "winget", "choco",
    "scoop", "apt ", "yum ", "dnf ", "brew ",
}

local function filter_input(line)
    line = line:gsub("^%s*(.-)%s*$", "%1")
    if line == "" then return false end

    -- 白名单优先
    local lower = line:lower()
    for _, prefix in ipairs(WHITELIST) do
        if lower:sub(1, #prefix) == prefix:lower() then
            return false
        end
    end

    -- 触发条件：包含中文 或 ??开头
    local trigger = false
    if line:find("[\xE4-\xE9][\x80-\xBF][\x80-\xBF]") then
        trigger = true
    elseif line:sub(1,2) == "??" then
        trigger = true
    end

    if not trigger then return false end

    -- 清空输入行
    if type(clink.setcommand) == "function" then clink.setcommand("")
    elseif type(clink.set_line) == "function" then clink.set_line("")
    elseif type(rl.set_buffer) == "function" then rl.set_buffer("")
    end

    -- 处理??前缀
    local task = line
    if task:sub(1,2) == "??" then
        task = task:sub(3):gsub("^%s+", "")
    end

    print("\x1b[36m🤖 Agent 处理中："..task.."\x1b[0m")

    -- 调用本地HTTP接口，curl自动解码chunked，逐块实时输出
    local encoded_task = url_encode(task)
    local cmd = string.format("curl -s -N --connect-timeout 5 \"%s?task=%s\"", AGENT_API, encoded_task)
    local handle = io.popen(cmd, "rb") -- 二进制模式打开
    local got_output = false
    if handle then
        while true do
            local chunk = handle:read(64) -- 每次读64字节
            if not chunk then break end
            if #chunk > 0 then
                io.write(chunk)
                io.flush() -- 立即输出
                got_output = true
            end
        end
        handle:close()
        print() -- 输出结束换行
        if not got_output then
            print("\x1b[31m❌ 服务未响应，请先启动服务\x1b[0m")
            print("\x1b[33m💡 运行 D:\\hanakoWorkspace\\ops-agent\\start-server.bat\x1b[0m")
        end
    else
        print("\x1b[31m❌ 无法连接服务\x1b[0m")
    end
    print("")
    return ""
end

-- 注册钩子
if type(clink.onfilterinput) == "function" then
    clink.onfilterinput(filter_input)
elseif type(clink.add_filter) == "function" then
    clink.add_filter("input", filter_input)
elseif type(clink.register_hook) == "function" then
    clink.register_hook("filterinput", filter_input)
end
