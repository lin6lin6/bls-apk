#!/bin/bash
# 检查 GitHub Actions CI 状态
REPO="lin6lin6/bls-apk"
BRANCH="bls-apk"

echo "=== 本地 git 状态 ==="
cd /root/.picoclaw/workspace/bls/apk
git log --oneline -5
echo ""
git status -sb
echo ""

echo "=== 检查 CI 运行状态 ==="
# 尝试用 gh CLI
if command -v gh >/dev/null 2>&1; then
  gh run list --repo "$REPO" --branch "$BRANCH" --limit 5
else
  echo "gh CLI 未安装，尝试 API..."
  # 尝试用 token
  TOKEN=$(git config --get remote.origin.url | grep -oP '(?<=github.com:)[^/]+/[^/]+' | head -1)
  echo "仓库: $TOKEN"
  # 尝试读取环境变量或配置文件中的 token
  if [ -f /root/.picoclaw/workspace/.gh_token ]; then
    TOKEN=$(cat /root/.picoclaw/workspace/.gh_token)
    curl -s -H "Authorization: token $TOKEN" "https://api.github.com/repos/$REPO/actions/runs?branch=$BRANCH&per_page=5" | python3 -m json.tool 2>/dev/null || echo "API 调用失败"
  else
    echo "未找到 GitHub token，无法查询 API"
    echo "可通过浏览器查看: https://github.com/$REPO/actions"
  fi
fi