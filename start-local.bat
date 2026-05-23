@echo off
echo ==========================================
echo   Load Balancer - Local Startup Script
echo ==========================================
echo.
echo Starting Backend Server 1 (port 8081)...
start "Backend-Server-1" cmd /k "cd backend-server && mvn spring-boot:run -Dspring-boot.run.arguments=\"--server.port=8081 --backend.name=server-1\""
timeout /t 5 /nobreak >nul

echo Starting Backend Server 2 (port 8082)...
start "Backend-Server-2" cmd /k "cd backend-server && mvn spring-boot:run -Dspring-boot.run.arguments=\"--server.port=8082 --backend.name=server-2\""
timeout /t 5 /nobreak >nul

echo Starting Backend Server 3 (port 8083)...
start "Backend-Server-3" cmd /k "cd backend-server && mvn spring-boot:run -Dspring-boot.run.arguments=\"--server.port=8083 --backend.name=server-3\""
timeout /t 10 /nobreak >nul

echo Starting Load Balancer (port 8080)...
start "Load-Balancer" cmd /k "cd balancer && mvn spring-boot:run"

echo.
echo ==========================================
echo   All services starting...
echo   Dashboard: http://localhost:8080
echo   Swagger:   http://localhost:8080/swagger-ui.html
echo ==========================================
