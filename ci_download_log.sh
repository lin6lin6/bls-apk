#!/bin/bash
# ci_download_log.sh — 下载 CI job 日志到 workspace
set -euo pipefail
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
OUT=/root/.picoclaw/workspace/bls/apk/ci_log.zip
curl -sL -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/lin6lin6/bls-apk/actions/jobs/156165012931/logs" -o "$OUT"
ls -la "$OUT"
head -c 300 "$OUT"