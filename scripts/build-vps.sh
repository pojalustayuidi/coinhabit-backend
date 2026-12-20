#!/usr/bin/env bash
set -euo pipefail
: "${IMAGE_TAG:?Expected a Git commit}"
[[ "$IMAGE_TAG" == "$(git rev-parse HEAD)" ]]
registry=ghcr.io/pojalustayuidi/coinhabit-backend
docker build -t "$registry/postgres:$IMAGE_TAG" -f Dockerfile.database .
docker build -t "$registry/nginx:$IMAGE_TAG" -f nginx/Dockerfile.coolify nginx
for service in auth-service habit-service savings-service gamification-service; do
    docker build --build-arg SERVICE="$service" -t "$registry/$service:$IMAGE_TAG" .
done
