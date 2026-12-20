#!/bin/bash
cd /root/.picoclaw/workspace/bls/apk
git add -A
git commit -m "fix: add neverForLocation to BLUETOOTH_SCAN for Android 12+ BLE scan"
git push origin main