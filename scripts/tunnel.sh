#!/usr/bin/env bash
#
# سرور را بالا می‌آورد و با تونلِ سریعِ کلودفلر یک آدرسِ عمومیِ HTTPS می‌گیرد.
# دامنه لازم نیست؛ آدرس به شکل https://<کلمات-تصادفی>.trycloudflare.com است.
#
#   npm run tunnel          # یا: bash scripts/tunnel.sh
#   PORT=8080 npm run tunnel
#
set -u

PORT="${PORT:-3000}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LOGDIR="$ROOT/data"
SRVLOG="$LOGDIR/tunnel-server.log"
TUNLOG="$LOGDIR/tunnel-cloudflared.log"

die() { printf '✖ %s\n' "$1" >&2; exit 1; }

command -v node >/dev/null 2>&1 || die 'node نصب نیست'
command -v cloudflared >/dev/null 2>&1 || die 'cloudflared نصب نیست — روی ترموکس: pkg install tur-repo && pkg install cloudflared'

[ -d "$ROOT/node_modules" ] || die 'وابستگی‌ها نصب نیستند — اول npm install'
mkdir -p "$LOGDIR"

# ── ۱) سرور ────────────────────────────────────────────────────────────────
if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/api/app_info"; then
    printf '• سرور از قبل روی پورت %s بالاست\n' "$PORT"
else
    printf '• راه‌اندازی سرور روی پورت %s …\n' "$PORT"
    PORT="$PORT" nohup node "$ROOT/server/cli.js" start >"$SRVLOG" 2>&1 &
    for _ in $(seq 1 30); do
        curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/api/app_info" && break
        sleep 1
    done
    curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/api/app_info" \
        || die "سرور بالا نیامد — $SRVLOG را ببین"
fi

# ── ۲) تونل ────────────────────────────────────────────────────────────────
printf '• ساخت تونل …\n'
: >"$TUNLOG"
nohup cloudflared tunnel --url "http://127.0.0.1:$PORT" >"$TUNLOG" 2>&1 &
TUNPID=$!

URL=""
for _ in $(seq 1 40); do
    URL="$(grep -oE 'https://[a-z0-9-]+\.trycloudflare\.com' "$TUNLOG" 2>/dev/null | head -1)"
    [ -n "$URL" ] && break
    kill -0 "$TUNPID" 2>/dev/null || die "cloudflared مرد — $TUNLOG را ببین"
    sleep 1
done
[ -n "$URL" ] || die 'آدرس تونل پیدا نشد (۴۰ ثانیه) — شاید DNS مشکل دارد؛ docs/Tunnel.md را ببین'

printf '\n  ✅ پلتفرم اینجاست:\n\n      %s\n\n' "$URL"
printf '  در ترموکس بزن تا اندروید سرور را نکشد:  termux-wake-lock\n'
printf '  بستن:  kill %s  و  pkill -f "cli.js start"\n\n' "$TUNPID"
printf '  ⚠ این آدرس تصادفی است و با هر بار اجرا عوض می‌شود.\n'
