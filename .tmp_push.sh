#!/bin/bash
cd /root/.picoclaw/workspace/bls-apk
git add -A
git commit -m "fix: remove unsupported suppressUnsupportedCompileSdk property"
git push origin main
echo "EXIT_CODE=$?"