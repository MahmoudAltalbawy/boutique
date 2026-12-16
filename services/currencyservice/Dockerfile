
# Copyright 2020 Google LLC
#
# Licensed under the Apache License, Version 2.0

ARG BUILDPLATFORM=linux/amd64

# Builder stage
FROM --platform=$BUILDPLATFORM node:24-alpine AS builder

RUN apk add --no-cache \
    python3 \
    make \
    g++

WORKDIR /usr/src/app

COPY package*.json ./

RUN npm ci --omit=dev

# Runtime stage
FROM alpine:3.24.1

# Install patched Node.js packages
RUN apk update && \
    apk upgrade --no-cache && \
    apk add --no-cache nodejs

WORKDIR /usr/src/app

COPY --from=builder /usr/src/app/node_modules ./node_modules

COPY . .

EXPOSE 7000

USER 1000

ENTRYPOINT ["node", "server.js"]

