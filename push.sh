#!/bin/bash
cd /root/.picoclaw/workspace/bls-apk
git push origin bls-apk 2>&1
echo "EXIT_CODE=$?"