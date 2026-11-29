#!/bin/sh
# 置いた Linux で、リポジトリを最新にしてイメージを作り、変換を流す（systemd の timer から呼ぶ。手でも可）。
# 引数は pipeline.py にそのまま渡す（例：--dry-run --only japan,switzerland）
set -eu
REPO=${REPO:-$HOME/carreplotter-roads}
WORK=${WORK:-/storage/misc/crroads}
ENV_FILE=${ENV_FILE:-$HOME/.config/crroads/r2.env}
MEMORY=${MEMORY:-24g}  # ほかのサービスを巻き込まないように、使えるメモリの上限
export DOCKER_HOST=${DOCKER_HOST:-unix:///run/user/$(id -u)/docker.sock}

git -C "$REPO" pull --ff-only -q
docker build -q -t carreplotter-roads "$REPO" >/dev/null
set -- --rm --name carreplotter-roads --memory "$MEMORY" --memory-swap "$MEMORY" -v "$WORK:/work" carreplotter-roads "$@"
if [ -f "$ENV_FILE" ]; then
    set -- --env-file "$ENV_FILE" "$@"
fi
exec docker run "$@"
