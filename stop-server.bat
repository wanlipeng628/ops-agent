
@echo off
echo 正在停止Agent服务...
taskkill /f /im javaw.exe 2>nul
echo ✅ 服务已停止
pause
