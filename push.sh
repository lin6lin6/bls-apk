#!/bin/bash
cd /root/.picoclaw/workspace/bls/apk
git add -A
git commit -m "fix: BLE scan robustness - add BT enable retry, batch callback, detailed logging"
git push origin bls-apk 2>&1
echo "EXIT_CODE=$?"