#!/data/data/com.deepseek.agent/files/usr/bin/sh
#
# First-run setup script for DeepSeek Agent
# Installs Node.js and the DeepSeek agent package

set -eu

echo "[setup] Updating package index..."
apt-get update -y 2>/dev/null || echo "[setup] WARNING: apt-get update failed"

echo "[setup] Installing Node.js LTS..."
apt-get install -y nodejs-lts 2>&1 || {
    echo "[setup] ERROR: Failed to install nodejs-lts"
    exit 1
}

echo "[setup] Node.js: $(node --version)"
echo "[setup] npm: $(npm --version)"

echo "[setup] Setup complete!"
echo "[setup] DeepSeek agent will be started by the Android app."
