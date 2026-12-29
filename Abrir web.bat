@echo off
chcp 65001 >nul
title Web de Codi
cd /d "%~dp0"
python web.py
pause
