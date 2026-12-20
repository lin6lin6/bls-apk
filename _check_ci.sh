#!/bin/bash
# 查最新 workflow run 状态
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
curl -s -H "Authorization: Bearer $TOKEN" "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs?per_page=3" | python3 -c "
import json,sys
d=json.load(sys.stdin)
for r in d.get('workflow_runs',[]):
    print(r['head_sha'][:7], '|', r['status'], '|', r['conclusion'], '|', r['created_at'], '|', r['name'])
"
