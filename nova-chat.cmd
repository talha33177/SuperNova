@echo off
rem Chat with Nova in the terminal, no phone needed. AI keys go in nova-keys.properties.
cd /d "%~dp0"
call gradlew.bat -q --console=plain :brain:installDist || exit /b 1
call brain\build\install\nova-chat\bin\nova-chat.bat
