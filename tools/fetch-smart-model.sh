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

asset=app/src/smart/assets/lfm3.gguf
checksum=3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4
verify() { printf '%s  %s\n' "$checksum" "$1" | sha256sum --check --status; }
if [[ -f "$asset" ]] && verify "$asset"; then exit 0; fi

mkdir -p "$(dirname "$asset")" build
partial="$(mktemp build/lfm3.gguf.XXXXXXXX)"
trap 'rm -f "$partial"' EXIT
repo=https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF/resolve/cd0c74c575b5c416f3011b5b4c298077f26ca8c2
curl --fail --location --retry 2 "$repo/LFM3-1.7B-Q4_K_M.gguf?download=true" -o "$partial"
verify "$partial" || { echo 'LFM3 model checksum mismatch' >&2; exit 1; }
mv "$partial" "$asset"
