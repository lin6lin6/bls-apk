#!/bin/bash
set -euo pipefail
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
WORKDIR="/root/.picoclaw/workspace/bls/apk"
TMP_DIR="$WORKDIR/.tmp"
mkdir -p "$TMP_DIR"
APK_ZIP="$TMP_DIR/bls-gateway-apk.zip"

echo "📥 下载 artifact..."
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/lin6lin6/bls-apk/actions/artifacts/17341184081/zip" \
    -o "$APK_ZIP"
echo "   下载完成: $(du -h "$APK_ZIP" | cut -f1)"

echo "📂 解压 APK..."
unzip -o "$APK_ZIP" -d "$TMP_DIR" > /dev/null

APK_OUT=""
if [ -f "$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk"
elif [ -f "$TMP_DIR/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app-debug.apk"
fi

if [ -n "${APK_OUT:-}" ]; then
    echo "✅ APK 就绪: $APK_OUT ($(du -h "$APK_OUT" | cut -f1))"
    cp "$APK_OUT" "$WORKDIR/bls-gateway-latest.apk"
    echo "✅ 已复制到: $WORKDIR/bls-gateway-latest.apk"
else
    echo "⚠️ 未找到 APK 文件"
    ls -la "$TMP_DIR/"
fi
echo "=== DONE ==="