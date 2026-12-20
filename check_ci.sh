#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
REPO="lin6lin6/bls-apk"
RUN_ID="50570982816"
RESP=$(curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID")
echo "$RESP" | python3 -c "
import sys, json
d = json.load(sys.stdin)
print(f\"status={d['status']}  conclusion={d.get('conclusion','')}\")
print(f\"head_commit={d.get('head_commit',{}).get('message','')[:80]}\")
"