#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
RESP=$(curl -s -H "Authorization: token $TOKEN" "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/50571508325")
echo "$RESP" | python3 -c "import sys,json; d=json.load(sys.stdin); print(f'status={d[\"status\"]} conclusion={d.get(\"conclusion\",\"\")} msg={d[\"head_commit\"][\"message\"][:60]}')"