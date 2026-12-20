#!/bin/bash
# ci_log_check.sh — 查询 GitHub Actions CI 失败日志
# 用法：bash ci_log_check.sh [run_id]
# 依赖：curl, python3, GitHub PAT（来自 .gh_token）
set -euo pipefail

REPO="lin6lin6/bls-apk"
RUN_ID="${1:-50610328817}"
TOKEN_FILE="/root/.picoclaw/workspace/.gh_token"
TOKEN="${GITHUB_TOKEN:-}"
if [ -z "$TOKEN" ] && [ -f "$TOKEN_FILE" ]; then
    TOKEN=$(cat "$TOKEN_FILE")
fi
[ -n "$TOKEN" ] || { echo "❌ 缺少 GitHub token"; exit 1; }

echo "📋 查询 run_id=$RUN_ID 的 jobs..."
JOBS_JSON=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/jobs")

echo "$JOBS_JSON" | python3 -c "
import sys, json
d = json.load(sys.stdin)
for j in d.get('jobs', []):
    print('=== job:', j['name'], '| conclusion:', j.get('conclusion'), '===')
    for s in j.get('steps', []):
        print('  step:', s['name'], '->', s.get('conclusion'))
    print('  log_url:', j.get('log_url'))
"

echo ""
echo "🔍 获取失败步骤日志..."
FAILED_JOB_ID=$(echo "$JOBS_JSON" | python3 -c "
import sys, json
d = json.load(sys.stdin)
for j in d.get('jobs', []):
    if j.get('conclusion') == 'failure':
        print(j['id'])
        break
")

if [ -z "$FAILED_JOB_ID" ]; then
    echo "⚠️ 未找到 failure job"
    exit 0
fi

curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/jobs/$FAILED_JOB_ID/logs" \
    | grep -E "(ERROR|FAILURE|error:|FAILED|Exception|Caused by|\.java:|BUILD FAILED)" | head -60