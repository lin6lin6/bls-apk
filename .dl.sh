#!/bin/bash
# 单次下载 CI artifact（run 50563264495 构建成功）
set -euo pipefail
TOKEN_FILE="/root/.picoclaw/workspace/.gh_token"
TOKEN=$(cat "$TOKEN_FILE")
REPO="lin6lin6/bls-apk"
RUN_ID=50563264495
WORKDIR="/root/.picoclaw/workspace/bls/apk"

ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
ARTIFACT_ID=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['id'])")
ARTIFACT_NAME=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['name'])")
echo "artifact: $ARTIFACT_NAME (id=$ARTIFACT_ID)"

TMP_DIR="$WORKDIR/.tmp"
mkdir -p "$TMP_DIR"
APK_ZIP="$TMP_DIR/${ARTIFACT_NAME}.zip"

curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/artifacts/$ARTIFACT_ID/zip" \
    -o "$APK_ZIP"

echo "下载完成: $(du -h "$APK_ZIP" | cut -f1)"
unzip -o "$APK_ZIP" -d "$TMP_DIR" > /dev/null
if [ -f "$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk"
elif [ -f "$TMP_DIR/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app-debug.apk"
else
    echo "未找到 APK，目录内容："
    ls -la "$TMP_DIR/"
    exit 1
fi
echo "APK 就绪: $APK_OUT ($(du -h "$APK_OUT" | cut -f1))"