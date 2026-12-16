@echo off
cd /d "%~dp0.."
docker compose -f compose.mongo.yml up -d --wait
if errorlevel 1 exit /b 1
cd /d "%~dp0..\backend"
start "PolyglotMesh Backend" cmd /k "mvn spring-boot:run"
cd /d "%~dp0..\frontend"
start "PolyglotMesh Frontend" cmd /k "npm install && npm run dev"
echo Open http://localhost:7070 once both servers start.
