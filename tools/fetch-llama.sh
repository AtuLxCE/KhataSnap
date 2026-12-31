#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

llama=third_party/llama.cpp
revision=8642541b255bfb5dc39cd351a178be09013a55d6
if [[ ! -d "$llama" ]]; then
    git clone --depth 1 --branch b11960 https://github.com/ggml-org/llama.cpp.git "$llama"
fi
if [[ "$(git -C "$llama" rev-parse HEAD)" != "$revision" ]]; then
    echo "Expected llama.cpp b11960 at $llama" >&2
    exit 1
fi
