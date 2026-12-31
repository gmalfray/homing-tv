@echo off
rem Remplace Homing une fois qu'il est ferme, puis le rouvre. Lance par ComputerInstaller, qui donne les chemins.
rem "ping" sert de pause : "timeout" refuse de tourner sans fenetre.
for /l %%i in (1,1,30) do (
  tasklist /fi "PID eq %HOMING_PID%" /nh | find "%HOMING_PID%" >nul || goto installer
  ping -n 2 127.0.0.1 >nul
)
:installer
start "" /wait msiexec /i "%HOMING_FILE%" /passive /norestart
start "" "%HOMING_APP%"
