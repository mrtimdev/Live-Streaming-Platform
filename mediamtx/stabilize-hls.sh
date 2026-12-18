#!/bin/sh
# Run inside a vendored MediaMTX 1.11.3 checkout. Fail on upstream drift.
set -eu
file=vendor/github.com/bluenviron/gohlslib/v2/muxer_stream.go
grep -q '^# github.com/bluenviron/gohlslib/v2 v2.1.3$' vendor/modules.txt
test "$(grep -Fc 'targetDuration := targetDuration(s.segments)' "$file")" = 1
# fMP4 segments close at an IDR. Reserve room for late IDRs from the first
# playlist onward. Preserve real EXTINF and the upstream oversize diagnostic.
sed '/targetDuration := targetDuration(s.segments)/a\
        if s.variant == MuxerVariantFMP4 {\
            targetDuration = max(6, targetDuration)\
        }
' "$file" > "$file.tmp"
mv "$file.tmp" "$file"
gofmt -w "$file"
