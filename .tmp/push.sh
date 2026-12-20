#!/bin/bash
set -e
cd /root/.picoclaw/workspace/bls-apk
# Extract token from remote URL
TOKEN=$(git config --get remote.origin.url | sed -E 's|https://([^@]+)@github.com/.*|\1|')
# Set credential helper that reads token from file
cat > /tmp/.gitcred <<EOF
https://x-access-token:${TOKEN}@github.com
EOF
chmod 600 /tmp/.gitcred
git -c credential.helper='store --file=/tmp/.gitcred' push origin bls-apk 2>&1 | tail -5
rm -f /tmp/.gitcred