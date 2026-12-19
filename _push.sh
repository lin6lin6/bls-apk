#!/bin/bash
cd /root/.picoclaw/workspace/bls/apk
git add -A
git commit -m "feat: add config persistence + gradle wrapper for CI build"
git push origin bls-apk
echo "=== DONE ==="
git log --oneline -3