#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
RUN_ID=50571508325
REPO="lin6lin6/bls-apk"
WORKDIR="/root/.picoclaw/workspace/bls/apk"
TMP_DIR="$WORKDIR/.tmp"
mkdir -p "$TMP_DIR"

# 1. 获取 artifact 列表
echo "📦 获取 artifact..."
ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
ARTIFACT_ID=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['id'])" 2>/dev/null)
ARTIFACT_NAME=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['name'])" 2>/dev/null)
echo "   artifact: $ARTIFACT_NAME (id=$ARTIFACT_ID)"

# 2. 下载
APK_ZIP="$TMP_DIR/${ARTIFACT_NAME}.zip"
echo "📥 下载 artifact..."
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/artifacts/$ARTIFACT_ID/zip" \
    -o "$APK_ZIP"
SIZE=$(du -h "$APK_ZIP" | cut -f1)
echo "   下载完成: $SIZE"

# 3. 解压
echo "📂 解压 APK..."
unzip -o "$APK_ZIP" -d "$TMP_DIR" > /dev/null 2>&1
APK_OUT=""
if [ -f "$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app/build/outputs/apk/debug/app-debug.apk"
elif [ -f "$TMP_DIR/app-debug.apk" ]; then
    APK_OUT="$TMP_DIR/app-debug.apk"
fi

if [ -n "$APK_OUT" ]; then
    FINAL_SIZE=$(du -h "$APK_OUT" | cut -f1)
    echo "✅ APK 就绪: $APK_OUT ($FINAL_SIZE)"
else
    echo "⚠️ 未找到 APK 文件"
    ls -la "$TMP_DIR/"
fi