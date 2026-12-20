#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)

# 获取最新 run ID
RUN_ID=$(curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs?branch=bls-apk&per_page=1" \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['workflow_runs'][0]['id'])")
echo "Latest RUN_ID: $RUN_ID"

# 获取失败日志
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/logs" \
  -o /tmp/ci_logs_$RUN_ID.zip
echo "Downloaded logs"

cd /tmp
rm -rf ci_logs_$RUN_ID
unzip -o ci_logs_$RUN_ID.zip -d ci_logs_$RUN_ID > /dev/null 2>&1
BUILD_LOG=$(find /tmp/ci_logs_$RUN_ID -name "*.txt" | head -1)
if [ -n "$BUILD_LOG" ]; then
  echo "=== BUILD LOG (last 80 lines) ==="
  tail -80 "$BUILD_LOG"
else
  echo "No log files found:"
  find /tmp/ci_logs_$RUN_ID -type f | head -20
fi