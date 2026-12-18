#!/bin/sh
# Isolate upstream sources and the patched dependency from the Go module cache.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:?Provide the output binary path}
case "$out" in /*) ;; *) out="$PWD/$out" ;; esac
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
go mod download github.com/bluenviron/mediamtx@v1.11.3
cp -R "$(go env GOMODCACHE)/github.com/bluenviron/mediamtx@v1.11.3/." .
chmod -R u+w .
go mod vendor
echo v1.11.3 > internal/core/VERSION
go generate ./internal/servers/hls
case "${GOOS:-$(go env GOOS)}/${GOARCH:-$(go env GOARCH)}" in
    linux/arm*) go generate ./internal/staticsources/rpicamera ;;
esac
sh "$here/stabilize-hls.sh"
CGO_ENABLED=0 go build -mod=vendor -trimpath -o "$out" .
