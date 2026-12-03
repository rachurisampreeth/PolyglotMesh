@echo off
cd /d "%~dp0..\backend"
start "PolyglotMesh Backend" cmd /k "mvn spring-boot:run"
cd /d "%~dp0..\frontend"
start "PolyglotMesh Frontend" cmd /k "npm install && npm run dev"
echo Open http://localhost:7070 once both servers start.
