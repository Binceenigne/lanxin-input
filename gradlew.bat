@echo off
python "%~dp0tools\gradle.py" %*
exit /b %ERRORLEVEL%
