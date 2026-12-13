#!/usr/bin/env bash
# Builds the rider page (index.html, css/, js/, data/) for static hosting (Cloudflare Pages:
# framing §11) into deploy/pages/dist, pointed at the API's URL. The API must allow the page's
# origin (CORS_ALLOWED_ORIGINS).
#   deploy/pages/build.sh https://api.commute-pool.example.com
set -euo pipefail
cd "$(dirname "$0")/../.."
api="${1:?usage: deploy/pages/build.sh <api-url>}"
rm -rf deploy/pages/dist && mkdir -p deploy/pages/dist
cp -R app/src/main/resources/static/. deploy/pages/dist/
printf 'window.COMMUTE_POOL_API = "%s";\n' "${api%/}" > deploy/pages/dist/config.js
# The page calls the API cross-origin there: allow it in the Content-Security-Policy.
origin="$(printf '%s' "$api" | sed -E 's#^(https?://[^/]+).*#\1#')"
sed -i.bak "s#connect-src 'self'#connect-src 'self' ${origin}#" deploy/pages/dist/index.html && rm deploy/pages/dist/index.html.bak
echo "deploy/pages/dist is ready: upload it to Cloudflare Pages (or 'npx wrangler pages deploy deploy/pages/dist')."
