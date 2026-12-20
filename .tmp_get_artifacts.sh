#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/50575887373/artifacts" \
  | python3 -c "
import sys,json
d=json.load(sys.stdin)
for a in d.get('artifacts',[]):
    print(a['name'], a['id'], a['size_in_bytes'])
"