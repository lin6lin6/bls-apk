#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
RUN_ID=50575887373
WORK=/root/.picoclaw/workspace/bls-apk/.tmp_ci_logs

# 获取 job_id
JOB_ID=$(curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/jobs" \
  | python3 -c "
import sys,json
d=json.load(sys.stdin)
for j in d.get('jobs',[]):
    if j['conclusion']=='failure':
        print(j['id'])
        break
")

echo "JOB_ID=$JOB_ID"
mkdir -p "$WORK"
cd "$WORK"

# 下载日志 zip
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/jobs/$JOB_ID/logs" \
  -o logs.zip
ls -la logs.zip
unzip -o -q logs.zip
ls -la
echo "=== FAILED STEP LOG ==="
# 找到 build 步骤的日志文件并输出
for f in *.txt; do
  if grep -q "Build debug APK" "$f" 2>/dev/null; then
    echo "--- $f ---"
    cat "$f"
  fi
done