#!/bin/bash
cd /root/.picoclaw/workspace/bls-apk
PAT=$(git config --get remote.origin.url | grep -oP 'github_pat_\S+@' | sed 's/@//')
# 1. 找 272b975 这次 run 的 artifact id
RUN_ID=$(curl -s -H "Authorization: token $PAT" "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs?branch=bls-apk&per_page=1" | python3 -c "import sys,json; print(json.load(sys.stdin)['workflow_runs'][0]['id'])")
echo "run_id=$RUN_ID"
curl -s -H "Authorization: token $PAT" "https://api.github.com/repos/lin6lin6/bls-apk/actions/runs/$RUN_ID/artifacts" -o artifacts.json
ART_ID=$(python3 -c "
import json
d=json.load(open('artifacts.json'))
for a in d.get('artifacts',[]):
    if a['name']=='bls-gateway-apk': print(a['id']); break
")
echo "art_id=$ART_ID"
# 2. 下载 artifact zip
curl -sL --max-time 500 -H "Authorization: token $PAT" "https://api.github.com/repos/lin6lin6/bls-apk/actions/artifacts/$ART_ID/zip" -o artifact.zip
echo "CURL_EXIT=$?"
ls -la artifact.zip
# 3. 解压并提取
rm -rf artifact_apk
unzip -o artifact.zip -d artifact_apk/ >/dev/null
ls -la artifact_apk/
cp artifact_apk/app-debug.apk new_build.apk
echo "=== 校验 ==="
head -c 4 new_build.apk | xxd | head -1
ls -la new_build.apk
unzip -l new_build.apk | tail -3
echo "ALL_DONE"
