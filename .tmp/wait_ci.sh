#!/bin/bash
# 等待 CI 完成并下载 APK
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token 2>/dev/null)
REPO="lin6lin6/bls-apk"
RUN_ID="50610069756"
WORKDIR="/root/.picoclaw/workspace/bls-apk"

echo "⏳ 轮询 CI 状态..."
CONCLUSION=""
while [ "$CONCLUSION" = "" ]; do
    sleep 15
    RESP=$(curl -s -H "Authorization: token $TOKEN" \
        "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID")
    STATUS=$(echo "$RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])" 2>/dev/null)
    CONCLUSION=$(echo "$RESP" | python3 -c "import sys,json; print(json.load(sys.stdin).get('conclusion','') or '')" 2>/dev/null)
    echo "   status=$STATUS  conclusion=$CONCLUSION"
    if [ "$CONCLUSION" = "cancelled" ] || [ "$CONCLUSION" = "failure" ]; then
        echo "❌ CI 构建失败: $CONCLUSION"
        exit 1
    fi
done

if [ "$CONCLUSION" = "success" ]; then
    echo "✅ CI 构建成功！"
else
    echo "❌ CI 结论异常: $CONCLUSION"
    exit 1
fi

# 下载 artifact
echo "📦 获取 artifact..."
ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
ARTIFACT_ID=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['id'])" 2>/dev/null)
ARTIFACT_NAME=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['name'])" 2>/dev/null)
echo "   artifact: $ARTIFACT_NAME (id=$ARTIFACT_ID)"

TMP_DIR="$WORKDIR/.tmp"
mkdir -p "$TMP_DIR"
APK_ZIP="$TMP_DIR/${ARTIFACT_NAME}.zip"

echo "📥 下载 artifact..."
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/artifacts/$ARTIFACT_ID/zip" \
    -o "$APK_ZIP"

SIZE=$(du -h "$APK_ZIP" | cut -f1)
echo "   下载完成: $SIZE"

echo "📂 解压 APK..."
unzip -o "$APK_ZIP" -d "$TMP_DIR" > /dev/null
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