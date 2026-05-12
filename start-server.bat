@echo off
chcp 65001 >nul
setlocal

:: 检查服务是否已经运行
netstat -ano | findstr :35729 >nul
if %errorlevel% equ 0 (
    echo ⚠️ Agent服务已经在运行了
    pause
    exit
)

:: 前台启动服务，显示所有日志
java -Dfile.encoding=UTF-8 -jar "D:\hanakoWorkspace\ops-agent\target\ops-agent-1.0-SNAPSHOT.jar" --server

:: 启动失败显示错误
echo ❌ 服务启动失败，按任意键退出
pause
