#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
assets=app/src/main/assets
mkdir -p "$assets"
work="$(mktemp -d "$assets/.download.XXXXXX")"
trap 'rm -rf "$work"' EXIT

verify() {
    printf '%s  %s\n' "$2" "$1" | sha256sum --check --status
}

fetch() {
    local target="$1" expected="$2" url="$3" packed_hash="${4:-}"
    if [[ -f "$target" ]] && verify "$target" "$expected"; then
        return
    fi
    curl --fail --location --retry 2 "$url" -o "$work/download"
    if [[ -n "$packed_hash" ]]; then
        verify "$work/download" "$packed_hash" || { echo "Archive checksum mismatch for $target" >&2; exit 1; }
        gzip -dc "$work/download" > "$work/model"
    else
        mv "$work/download" "$work/model"
    fi
    verify "$work/model" "$expected" || { echo "Model checksum mismatch for $target" >&2; exit 1; }
    mv "$work/model" "$target"
}

tiny=https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models
fetch "$assets/tinyasr-english.tzf" 78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69 \
    "$tiny/en-ru-uk.tzf.gz" 5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53
fetch "$assets/tinyasr-vad.onnx" f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31 \
    "$tiny/silero_vad.onnx.gz" 4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13
fetch "$assets/paisa-ne-small-q4.bin" baa50a50d7e134792cd219aa8398c9ec29f4e521d8b34a3b718c5745913e3614 \
    https://huggingface.co/Anurag9817/whisper-small-nepali-ggml/resolve/1452520571fb2daeda82ca80cb10ef15efc5f651/ggml-small-nepali-q4_0.bin
