#!/bin/bash
#
# ci_logs.sh — 下载 GitHub Actions CI 构建日志（成功/失败均可）
# 用法：bash ci_logs.sh [run_id]
#   不传 run_id → 自动取最新一次 run
# 依赖：curl, python3, GitHub PAT（.gh_token 或 GITHUB_TOKEN 环境变量）
#
set -euo pipefail

REPO="lin6lin6/bls-apk"
BRANCH="bls-apk"
WORKDIR="/root/.picoclaw/workspace/bls-apk"
OUT_DIR="$WORKDIR/ci-logs"
TOKEN="${GITHUB_TOKEN:-}"

error() { echo "❌ $*" >&2; exit 1; }

# ---- Token 检查 ----
if [ -z "$TOKEN" ]; then
    TOKEN_FILE="/root/.picoclaw/workspace/.gh_token"
    if [ -f "$TOKEN_FILE" ]; then
        TOKEN=$(cat "$TOKEN_FILE")
    fi
fi
[ -n "$TOKEN" ] || error "需要 GitHub token: 设置 GITHUB_TOKEN 环境变量 或 创建 .gh_token 文件"

# ---- 获取 run_id ----
if [ -n "${1:-}" ]; then
    RUN_ID="$1"
    echo "📋 使用指定 run_id: $RUN_ID"
else
    echo "🔍 获取最新 CI run..."
    sleep 2
    RUN_ID=$(curl -s -H "Authorization: token $TOKEN" \
        "https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=1" \
        | python3 -c "import sys,json; d=json.load(sys.stdin); r=d['workflow_runs'][0]; print(r['id']); import sys; print(f\"  status={r['status']}  conclusion={r.get('conclusion','')}  commit={r['head_commit']['message'][:60]}\", file=sys.stderr)" 2>&1) || error "无法获取 CI run_id"
    echo "   run_id: $RUN_ID"
fi

# ---- 下载日志 ----
mkdir -p "$OUT_DIR"
LOG_FILE="$OUT_DIR/run_${RUN_ID}.log"

echo "📥 下载 CI 日志 → $LOG_FILE"
HTTP_CODE=$(curl -sL -w "%{http_code}" -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/logs" \
    -o "$LOG_FILE")

if [ "$HTTP_CODE" = "200" ]; then
    SIZE=$(du -h "$LOG_FILE" | cut -f1)
    echo "✅ 日志下载完成: $SIZE"
    echo ""
    echo "📊 日志摘要（最后 80 行）:"
    echo "─────────────────────────────────────────"
    tail -80 "$LOG_FILE"
    echo "─────────────────────────────────────────"
    echo ""
    echo "📂 完整日志: $LOG_FILE"
else
    echo "⚠️ HTTP $HTTP_CODE — 日志可能尚未生成（CI 还在运行中）"
    echo "   稍后重试: bash ci_logs.sh $RUN_ID"
fi

# ---- 如果构建失败，额外下载 failure-logs artifact ----
CONCLUSION=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID" \
    | python3 -c "import sys,json; print(json.load(sys.stdin).get('conclusion',''))" 2>/dev/null)

if [ "$CONCLUSION" = "failure" ]; then
    echo ""
    echo "🔴 构建失败！下载 build-failure-logs artifact..."
    ARTIFACTS=$(curl -s -H "Authorization: token $TOKEN" \
        "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/artifacts")
    FAIL_ID=$(echo "$ARTIFACTS" | python3 -c "
import sys,json
d=json.load(sys.stdin)
for a in d.get('artifacts',[]):
    if 'failure' in a['name'].lower():
        print(a['id']); break
else:
    print('')
" 2>/dev/null)

    if [ -n "$FAIL_ID" ]; then
        FAIL_ZIP="$OUT_DIR/build-failure-logs-run_${RUN_ID}.zip"
        curl -sL -H "Authorization: token $TOKEN" \
            "https://api.github.com/repos/$REPO/actions/artifacts/$FAIL_ID/zip" \
            -o "$FAIL_ZIP"
        echo "   ✅ 失败日志 artifact: $FAIL_ZIP"
        unzip -o "$FAIL_ZIP" -d "$OUT_DIR/run_${RUN_ID}_failure/" > /dev/null 2>&1
        echo "   📂 解压至: $OUT_DIR/run_${RUN_ID}_failure/"
        echo "   📄 gradle-build.log:"
        cat "$OUT_DIR/run_${RUN_ID}_failure/gradle-build.log" 2>/dev/null | tail -60
    else
        echo "   ⚠️ 未找到 build-failure-logs artifact（workflow 可能未配置失败日志上传）"
    fi
fi

echo "=== DONE ==="