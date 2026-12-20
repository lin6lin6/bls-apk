#!/bin/bash
TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
FILE="app/src/main/java/com/bls/gateway/MainActivity.java"
REPO="lin6lin6/bls-apk"

# 获取当前文件内容
CONTENT=$(curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/$REPO/contents/$FILE" \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['content'])")

# 解码并添加 import
echo "$CONTENT" | base64 -d > /tmp/MainActivity.java
sed -i 's/import android.widget.EditText;/import android.widget.EditText;\nimport android.widget.LinearLayout;/' /tmp/MainActivity.java

# 重新编码
NEW_CONTENT=$(base64 -w0 /tmp/MainActivity.java)

# 获取当前 SHA
SHA=$(curl -sL -H "Authorization: token $TOKEN" \
  "https://api.github.com/repos/$REPO/contents/$FILE" \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['sha'])")

# 更新文件
RESULT=$(curl -sL -X PUT -H "Authorization: token $TOKEN" -H "Content-Type: application/json" \
  -d "{\"message\":\"fix: add missing LinearLayout import\",\"content\":\"$NEW_CONTENT\",\"sha\":\"$SHA\"}" \
  "https://api.github.com/repos/$REPO/contents/$FILE")

echo "$RESULT" | python3 -c "import sys,json; d=json.load(sys.stdin); print('OK' if 'content' in d else d.get('message','ERROR'))"