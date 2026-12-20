#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
REPO="lin6lin6/bls-apk"
RUN_ID="50595490513"

# 获取 artifact
ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
ARTIFACT_ID=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['id'])" 2>/dev/null)
echo "artifact_id=$ARTIFACT_ID"

# 下载
TMP_DIR="/root/.picoclaw/workspace/bls-apk/.tmp"
mkdir -p "$TMP_DIR"
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/artifacts/$ARTIFACT_ID/zip" \
    -o "$TMP_DIR/bls-gateway-apk.zip"

# 解压
unzip -o "$TMP_DIR/bls-gateway-apk.zip" -d "$TMP_DIR" > /dev/null 2>&1
APK_OUT="$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK_OUT" ]; then
    cp "$APK_OUT" /root/.picoclaw/workspace/bls-apk/bls-gateway-latest.apk
    echo "✅ APK 就绪: $(du -h /root/.picoclaw/workspace/bls-apk/bls-gateway-latest.apk | cut -f1)"
else
    echo "❌ 未找到 APK"
    ls -la "$TMP_DIR/"
fi