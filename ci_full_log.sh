#!/bin/bash
# ci_full_log.sh — 下载 CI 完整日志并提取编译错误上下文
set -euo pipefail
REPO="lin6lin6/bls-apk"
RUN_ID="${1:-50610328817}"
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)

# 获取失败 job id
JOB_ID=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID/jobs" \
    | python3 -c "
import sys, json
d = json.load(sys.stdin)
for j in d.get('jobs', []):
    if j.get('conclusion') == 'failure':
        print(j['id']); break
")

echo "failed job: $JOB_ID"
cd /tmp
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/jobs/$JOB_ID/logs" -o ci_log.zip
unzip -o -q ci_log.zip -d ci_log_dir
# 提取编译错误上下文（前后各 8 行）
grep -rn "error:" ci_log_dir/ | head -5
echo "=== 上下文 ==="
grep -rn -B 8 -A 8 "error:" ci_log_dir/*.txt 2>/dev/null | head -60