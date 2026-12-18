FROM golang:1.27.5-alpine AS builder
WORKDIR /build
COPY build.sh stabilize-hls.sh ./
RUN sh build.sh /mediamtx

FROM bluenviron/mediamtx:1.11.3
COPY --from=builder /mediamtx /mediamtx
