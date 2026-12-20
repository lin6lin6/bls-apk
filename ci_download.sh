#!/bin/bash
#
# ci_download.sh — GitHub Actions CI 构建触发 + APK 自动下载
# 用法：bash ci_download.sh [commit_msg]
# 依赖：curl, python3, GitHub PAT
# Token 来源优先级：GITHUB_TOKEN 环境变量 > .gh_token 文件 > 参数传入
#
set -euo pipefail

REPO="lin6lin6/bls-apk"
BRANCH="bls-apk"
TOKEN="${GITHUB_TOKEN:-}"
COMMIT_MSG="${1:-$(date '+%Y-%m-%d %H:%M')}"
WORKDIR="/root/.picoclaw/workspace/bls-apk"

error() { echo "❌ $*" >&2; exit 1; }

# ---- Token 检查 ----
if [ -z "$TOKEN" ]; then
    TOKEN_FILE="/root/.picoclaw/workspace/.gh_token"
    if [ -f "$TOKEN_FILE" ]; then
        TOKEN=$(cat "$TOKEN_FILE")
    fi
fi
[ -n "$TOKEN" ] || error "需要 GitHub token: 设置 GITHUB_TOKEN 环境变量 或 创建 .gh_token 文件"

# ---- 1. 推送代码触发 CI ----
echo "📤 推送代码触发 CI..."
cd "$WORKDIR"
git add -A
git commit -m "$COMMIT_MSG" 2>/dev/null || echo "(无变更，跳过 commit)"
git push origin "$BRANCH"
echo "✅ 代码已推送"

# ---- 2. 等待 CI 启动，获取 run_id ----
echo "⏳ 等待 CI 启动..."
sleep 5
RUN_ID=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=1" \
    | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['workflow_runs'][0]['id'])" 2>/dev/null) || \
    error "无法获取 CI run_id，请检查 token 权限"
echo "   run_id: $RUN_ID"

# ---- 3. 轮询 CI 状态 ----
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
        error "CI 构建失败: $CONCLUSION"
    fi
done

if [ "$CONCLUSION" = "success" ]; then
    echo "✅ CI 构建成功！"
else
    error "CI 结论异常: $CONCLUSION"
fi

# ---- 4. 获取 artifact ----
echo "📦 获取 artifact..."
ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
ARTIFACT_ID=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['id'])" 2>/dev/null)
ARTIFACT_NAME=$(echo "$ARTIFACTS" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d['artifacts'][0]['name'])" 2>/dev/null)
echo "   artifact: $ARTIFACT_NAME (id=$ARTIFACT_ID)"

# ---- 5. 下载 APK ----
TMP_DIR="$WORKDIR/.tmp"
mkdir -p "$TMP_DIR"
APK_ZIP="$TMP_DIR/${ARTIFACT_NAME}.zip"

echo "📥 下载 artifact..."
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/artifacts/$ARTIFACT_ID/zip" \
    -o "$APK_ZIP"

SIZE=$(du -h "$APK_ZIP" | cut -f1)
echo "   下载完成: $SIZE"

# ---- 6. 解压 ----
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
    echo "⚠️ 未找到 APK 文件，请检查 artifact 内容"
    ls -la "$TMP_DIR/"
fi
echo "=== DONE ==="