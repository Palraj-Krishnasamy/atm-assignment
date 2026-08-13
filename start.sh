#!/usr/bin/env bash
set -e

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
BACKEND_DIR="$ROOT_DIR/backend"
FRONTEND_DIR="$ROOT_DIR/frontend"

echo "=========================================="
echo " Starting ATM Application"
echo "=========================================="

cleanup() {
    echo ""
    echo "Stopping ATM application..."

    if [ -n "${BACKEND_PID:-}" ]; then
        kill "$BACKEND_PID" 2>/dev/null || true
    fi

    if [ -n "${FRONTEND_PID:-}" ]; then
        kill "$FRONTEND_PID" 2>/dev/null || true
    fi
}

trap cleanup INT TERM EXIT

# --------------------------------------------------
# 1. Check Java
# --------------------------------------------------

if ! command -v java >/dev/null 2>&1; then
    echo "ERROR: Java was not found in PATH."
    exit 1
fi

echo "Java:"
java -version

# --------------------------------------------------
# 2. Check Maven
# --------------------------------------------------

if command -v mvn >/dev/null 2>&1; then
    MVN="mvn"
else
    echo "ERROR: Maven (mvn) was not found."
    echo "Please install Maven or add it to PATH."
    exit 1
fi

echo "Maven:"
"$MVN" -version

# --------------------------------------------------
# 3. Check Node
# --------------------------------------------------

if ! command -v node >/dev/null 2>&1; then
    echo "ERROR: Node.js was not found in PATH."
    exit 1
fi

echo "Node:"
node --version

NODE_MAJOR="$(node -p "process.versions.node.split('.')[0]")"
NODE_MINOR="$(node -p "process.versions.node.split('.')[1]")"
if [ "$NODE_MAJOR" -lt 20 ] || { [ "$NODE_MAJOR" -eq 20 ] && [ "$NODE_MINOR" -lt 19 ]; }; then
    echo "ERROR: Vite requires Node.js 20.19+ or 22.12+."
    echo "Please upgrade Node.js before running the application."
    exit 1
fi

# --------------------------------------------------
# 4. Check npm
# --------------------------------------------------

if ! command -v npm >/dev/null 2>&1; then
    echo "ERROR: npm was not found in PATH."
    exit 1
fi

echo "npm:"
npm --version

# --------------------------------------------------
# 5. Start Spring Boot
# --------------------------------------------------

echo ""
echo "Starting Spring Boot backend..."
echo "Backend directory: $BACKEND_DIR"

cd "$BACKEND_DIR"

"$MVN" spring-boot:run &
BACKEND_PID=$!

echo "Backend PID: $BACKEND_PID"

# --------------------------------------------------
# 6. Wait for backend
# --------------------------------------------------

echo ""
echo "Waiting for backend..."

BACKEND_READY=false

for i in {1..60}; do

    if curl -s http://localhost:8080/api/health >/dev/null 2>&1; then
        BACKEND_READY=true
        break
    fi

    echo "Waiting... ($i/60)"
    sleep 1
done

if [ "$BACKEND_READY" != "true" ]; then
    echo ""
    echo "ERROR: Spring Boot backend did not start."
    echo ""
    echo "Check the backend output above."
    exit 1
fi

echo ""
echo "Backend is UP!"
echo "http://localhost:8080"

# --------------------------------------------------
# 7. Install React dependencies
# --------------------------------------------------

echo ""
echo "Preparing React frontend..."

cd "$FRONTEND_DIR"

if [ ! -d "node_modules" ]; then
    echo "Installing npm dependencies..."
    npm install
else
    echo "node_modules already exists. Skipping npm install."
fi

# --------------------------------------------------
# 8. Start React
# --------------------------------------------------

echo ""
echo "Starting React frontend..."

npm run dev -- --host 0.0.0.0 &
FRONTEND_PID=$!

echo "Frontend PID: $FRONTEND_PID"

# --------------------------------------------------
# 9. Wait for frontend
# --------------------------------------------------

echo ""
echo "Waiting for frontend..."

FRONTEND_READY=false

for i in {1..30}; do

    if curl -s http://localhost:5173 >/dev/null 2>&1; then
        FRONTEND_READY=true
        break
    fi

    echo "Waiting... ($i/30)"
    sleep 1
done

if [ "$FRONTEND_READY" != "true" ]; then
    echo ""
    echo "ERROR: React frontend did not start."
    echo ""
    echo "Try running this manually:"
    echo ""
    echo "cd frontend"
    echo "npm run dev -- --host 0.0.0.0"
    exit 1
fi

echo ""
echo "=========================================="
echo " ATM APPLICATION STARTED"
echo "=========================================="
echo ""
echo "Frontend:"
echo "http://localhost:5173"
echo ""
echo "Backend:"
echo "http://localhost:8080"
echo ""
echo "Health:"
echo "http://localhost:8080/api/health"
echo ""
echo "Press Ctrl+C to stop the application."
echo "=========================================="
echo ""

# IMPORTANT:
# Keep this script alive.
# Otherwise the EXIT trap will immediately kill both processes.
wait "$FRONTEND_PID"