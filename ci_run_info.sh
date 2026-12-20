#!/bin/bash
# ci_run_info.sh — 查询 CI run 详情
set -euo pipefail
REPO="lin6lin6/bls-apk"
RUN_ID="${1:-50610328817}"
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
curl -s -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/actions/runs/$RUN_ID" \
    | python3 -c "
import sys, json
d = json.load(sys.stdin)
print('head_sha:', d['head_sha'])
print('created:', d['created_at'])
print('msg:', d['head_commit']['message'][:100])
"