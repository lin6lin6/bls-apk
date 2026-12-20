#!/bin/bash
# 等待 CI 构建并下载 APK
set -euo pipefail
REPO="lin6lin6/bls-apk"
BRANCH="bls-apk"
TOKEN_FILE="/root/.picoclaw/workspace/.gh_token"
WORKDIR="/root/.picoclaw/workspace/bls/apk"

[ -f "$TOKEN_FILE" ] || { echo "❌ 无 token 文件"; exit 1; }
TOKEN=$(cat "$TOKEN_FILE")

echo "⏳ 等待 CI 启动..."
sleep 8
RUN_ID=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=1" \
    | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['workflow_runs'][0]['id'])" 2>/dev/null)
echo "   run_id: $RUN_ID"

echo "🔄 轮询 CI 状态..."
CONCLUSION=""
while [ "$CONCLUSION" = "" ]; do
    sleep 15
    RESP=$(curl -s -H "Authorization: token $TOKEN" \
        "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID")
    STATUS=$(echo "$RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])" 2>/dev/null)
    CONCLUSION=$(echo "$RESP" | python3 -c "import sys,json; print(json.load(sys.stdin).get('conclusion','') or '')" 2>/dev/null)
    echo "   status=$STATUS  conclusion=$CONCLUSION"
    if [ "$CONCLUSION" = "cancelled" ] || [ "$CONCLUSION" = "failure" ]; then
        echo "❌ CI 失败"
        exit 1
    fi
done

if [ "$CONCLUSION" != "success" ]; then
    echo "❌ CI 结论异常: $CONCLUSION"
    exit 1
fi
echo "✅ CI 构建成功！"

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
echo "   下载完成: $(du -h "$APK_ZIP" | cut -f1)"

echo "📂 解压 APK..."
unzip -o "$APK_ZIP" -d "$TMP_DIR" > /dev/null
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