#!/bin/bash
# 诊断 CI 构建日志：下载最新 run 日志并提取错误行
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
WORKDIR=/root/.picoclaw/workspace/bls-apk/.ci_logs
mkdir -p "$WORKDIR"

RUN_ID=$(curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs?branch=bls-apk&per_page=1" \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['workflow_runs'][0]['id'])")
echo "Latest RUN_ID: $RUN_ID"

curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/logs" \
  -o "$WORKDIR/logs.zip"
cd "$WORKDIR"
rm -rf extracted
unzip -o logs.zip -d extracted > /dev/null 2>&1
BUILD_LOG=$(find "$WORKDIR/extracted" -name "*.txt" | head -1)
if [ -n "$BUILD_LOG" ]; then
  echo "=== ERROR LINES ==="
  grep -n -iE "error|FAILED|fatal|exception" "$BUILD_LOG" | head -40
  echo ""
  echo "=== LAST 40 LINES ==="
  tail -40 "$BUILD_LOG"
else
  echo "No log files found:"
  find "$WORKDIR/extracted" -type f | head -20
fi