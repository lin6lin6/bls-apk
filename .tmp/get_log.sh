#!/bin/bash
# 获取 CI 失败日志
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token 2>/dev/null)
REPO="lin6lin6/bls-apk"
RUN_ID="50610069756"

echo "📋 获取失败步骤..."
STEPS=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/jobs")
echo "$STEPS" | python3 -c "
import sys, json
d = json.load(sys.stdin)
for job in d.get('jobs', []):
    print(f\"Job: {job['name']}  conclusion={job['conclusion']}\")
    for step in job.get('steps', []):
        mark = '❌' if step['conclusion'] == 'failure' else '  '
        print(f\"{mark} {step['name']}  ({step['conclusion']})\")
" 2>&1

echo ""
echo "📜 下载完整日志（最后200行）..."
LOG_URL=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/logs" \
    -D - -o /dev/null | grep -i location | tr -d '\r' | awk '{print $2}')
if [ -n "$LOG_URL" ]; then
    curl -sL -H "Authorization: token $TOKEN" "$LOG_URL" -o /tmp/ci_log.txt
    echo "--- 日志尾部 ---"
    tail -200 /tmp/ci_log.txt
else
    echo "无法获取日志 URL"
fi