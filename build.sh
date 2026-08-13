#!/usr/bin/env bash

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"

echo "======================================"
echo "          ATM APPLICATION BUILD"
echo "======================================"
echo ""

FAILED=false

# --------------------------------------------------
# 1. Check Java
# --------------------------------------------------

echo "[1/5] Checking Java..."

if ! command -v java >/dev/null 2>&1; then
    echo ""
    echo "ERROR: Java was not found."
    echo "Please install Java 21+ and make sure 'java' is in PATH."
    FAILED=true
else
    java -version
fi

echo ""

# --------------------------------------------------
# 2. Check Maven
# --------------------------------------------------

echo "[2/5] Checking Maven..."

cd "$ROOT_DIR/backend"

if [ -x "./mvnw" ]; then
    MVN="./mvnw"
elif command -v mvn >/dev/null 2>&1; then
    MVN="mvn"
else
    echo ""
    echo "ERROR: Maven was not found."
    echo "Either provide Maven Wrapper (mvnw) or install Maven."
    FAILED=true
fi

echo ""

# --------------------------------------------------
# 3. Build Spring Boot
# --------------------------------------------------

if [ "$FAILED" = false ]; then

    echo "[3/5] Building Spring Boot backend..."
    echo ""

    $MVN clean package

    if [ $? -ne 0 ]; then
        echo ""
        echo "======================================"
        echo "       BACKEND BUILD FAILED"
        echo "======================================"
        echo ""
        echo "Check the Maven error messages above."
        echo ""
        read -p "Press Enter to exit..."
        exit 1
    fi

    echo ""
    echo "Backend build SUCCESSFUL."
fi

echo ""

# --------------------------------------------------
# 4. Check Node / npm
# --------------------------------------------------

echo "[4/5] Checking Node.js and npm..."

cd "$ROOT_DIR/frontend"

if ! command -v node >/dev/null 2>&1; then
    echo ""
    echo "ERROR: Node.js was not found."
    echo "Please install Node.js 20.19+ or 22.12+."
    FAILED=true
else
    echo "Node:"
    node --version
fi

if ! command -v npm >/dev/null 2>&1; then
    echo ""
    echo "ERROR: npm was not found."
    FAILED=true
else
    echo "npm:"
    npm --version
fi

echo ""

if [ "$FAILED" = true ]; then
    echo "======================================"
    echo "          BUILD CHECK FAILED"
    echo "======================================"
    echo ""
    read -p "Press Enter to exit..."
    exit 1
fi

# --------------------------------------------------
# 5. Install + Build React
# --------------------------------------------------

echo "[5/5] Installing React dependencies..."
echo ""

npm install

if [ $? -ne 0 ]; then
    echo ""
    echo "======================================"
    echo "       NPM INSTALL FAILED"
    echo "======================================"
    echo ""
    echo "Check the npm error messages above."
    echo ""
    read -p "Press Enter to exit..."
    exit 1
fi

echo ""
echo "React dependencies installed successfully."
echo ""

echo "Building React frontend..."
echo ""

npm run build

if [ $? -ne 0 ]; then
    echo ""
    echo "======================================"
    echo "       FRONTEND BUILD FAILED"
    echo "======================================"
    echo ""
    echo "Check the Vite/npm error messages above."
    echo ""
    read -p "Press Enter to exit..."
    exit 1
fi

echo ""
echo "======================================"
echo "          BUILD SUCCESSFUL"
echo "======================================"
echo ""
echo "Backend:"
echo "  $ROOT_DIR/backend/target/"
echo ""
echo "Frontend:"
echo "  $ROOT_DIR/frontend/dist/"
echo ""
echo "You can now run:"
echo ""
echo "  ./start.sh"
echo ""

read -p "Press Enter to exit..."