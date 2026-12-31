@echo off
rem Chemins complets : Git ou d'autres outils peuvent installer un autre "find".
set S=%SystemRoot%\System32
rem Remplace Homing une fois qu'il est ferme, puis le rouvre. Lance par ComputerInstaller, qui donne les chemins.
rem "ping" sert de pause : "timeout" refuse de tourner sans fenetre.
for /l %%i in (1,1,30) do (
  %S%\tasklist /fi "PID eq %HOMING_PID%" /nh | %S%\find "%HOMING_PID%" >nul || goto installer
  %S%\ping -n 2 127.0.0.1 >nul
)
:installer
start "" /wait %S%\msiexec /i "%HOMING_FILE%" /passive /norestart
set HOMING_ROUVERT=1
start "" "%HOMING_APP%"
