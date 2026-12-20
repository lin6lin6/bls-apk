#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
RUN_ID=50575887373

# 1. 列出 artifact
echo "=== Artifacts ==="
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/artifacts" \
  | python3 -c "
import sys,json
d=json.load(sys.stdin)
for a in d.get('artifacts',[]):
    print(a['name'], a['id'], a['size_in_bytes'])
"

# 2. 列出 jobs 看哪步失败
echo ""
echo "=== Jobs ==="
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/jobs" \
  | python3 -c "
import sys,json
d=json.load(sys.stdin)
for j in d.get('jobs',[]):
    print('JOB:', j['name'], j['conclusion'])
    for s in j.get('steps',[]):
        print(f\"  STEP: {s['name']} => {s['conclusion']}\")
"