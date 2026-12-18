@echo off
chcp 65001 >nul
cd /d "%~dp0"
title Nova VDS ajani

rem Gerekli kutuphaneler (ilk seferde kurulur)
python -m pip install --quiet mss psutil

rem Nova'nin VDS'e ulasabilmesi icin guvenlik duvarinda 8765 portunu ac (yonetici olarak calistirinca)
netsh advfirewall firewall show rule name="Nova VDS" >nul 2>&1 || netsh advfirewall firewall add rule name="Nova VDS" dir=in action=allow protocol=TCP localport=8765 >nul 2>&1

:dongu
python nova_vds.py
echo Ajan kapandi, 10 saniye sonra yeniden baslatiliyor...
timeout /t 10 >nul
goto dongu
