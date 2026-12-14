#!/usr/bin/env bash
# Copy listing photos from the local uploads directory to the S3 photo bucket.
#
#   scripts/ops/migrate-photos-to-s3.sh <uploads-dir> <bucket> [prefix]
#
# Safe to re-run: it only uploads files that are missing or changed, and deletes nothing.
# Photo URLs do not change, and the API falls back to local disk for any photo not yet copied,
# so this can run while the site is live. Needs the AWS CLI with credentials for the bucket.
set -euo pipefail
src="${1:?uploads directory, e.g. /data/uploads}"
bucket="${2:?bucket name}"
prefix="${3:-photos/}"
[ -d "$src" ] || { echo "No such directory: $src" >&2; exit 1; }
command -v aws >/dev/null || { echo "AWS CLI not found" >&2; exit 1; }

# Image files only (the API serves just names of 32 hex characters plus one of these extensions).
aws s3 sync "$src" "s3://$bucket/$prefix" \
  --exclude '*' \
  --include '*.jpg' --include '*.png' --include '*.webp' --include '*.gif' \
  --sse AES256 \
  --cache-control 'public, max-age=31536000, immutable'

local_count=$(ls -1 "$src" | grep -Ec '^[a-f0-9]{32}\.(jpg|png|webp|gif)$' || true)
remote_count=$(aws s3 ls "s3://$bucket/$prefix" | wc -l | tr -d ' ')
echo "Local photos: $local_count. Objects under s3://$bucket/$prefix: $remote_count."
