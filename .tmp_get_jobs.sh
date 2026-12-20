#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
# Get failed job log
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/50575887373/jobs" \
  | python3 -c "
import sys,json
d=json.load(sys.stdin)
for j in d.get('jobs',[]):
    print('JOB:', j['name'], j['conclusion'])
    for s in j.get('steps',[]):
        print(f\"  STEP: {s['name']} => {s['conclusion']}\")
    print('LOG_URL:', j.get('logs_url',''))
"