#!/usr/bin/env bash
# Installs (or updates) FriendNPCs, and the WebConsole plugin (a website for the server's log,
# who's online and commands), on a Paper server. WEBCONSOLE=0 skips the web console.
#
#   curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | bash
#
# Finds the server folder by itself. If it picks wrong, or finds several, point it at the
# right one:
#
#   curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | SERVER_DIR=/opt/minecraft bash
#
# If the server runs as a systemd service, it warns players over RCON (when RCON is on)
# and restarts the service. Otherwise it tells you to restart the server yourself.
set -euo pipefail

JAR_URL="${JAR_URL:-https://raw.githubusercontent.com/david112345/friendnpcs/main/dist/FriendNPCs.jar}"
WEB_URL="${WEB_URL:-https://raw.githubusercontent.com/david112345/friendnpcs/main/dist/WebConsole.jar}"
WEBCONSOLE="${WEBCONSOLE:-1}"
SERVER_DIR="${SERVER_DIR:-}"

say()  { printf '\033[1;32m==>\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m!!\033[0m %s\n' "$*"; }
die()  { printf '\033[1;31mxx\033[0m %s\n' "$*" >&2; exit 1; }

# ---------------------------------------------------------------- find the server

looks_like_server() {
    [ -f "$1/server.properties" ] || return 1
    [ -d "$1/plugins" ] && return 0
    ls "$1"/*.jar 2>/dev/null | grep -qi paper
}

if [ -z "$SERVER_DIR" ]; then
    say "Looking for your Paper server..."
    mapfile -t found < <(find / -maxdepth 8 \( -path /proc -o -path /sys -o -path /dev -o -path /run -o -path /snap \
        -o -path /var/lib/docker -o -path /usr -o -path /boot \) -prune -o \
        -name server.properties -printf '%h\n' 2>/dev/null | sort -u)
    candidates=()
    for d in "${found[@]}"; do looks_like_server "$d" && candidates+=("$d"); done
    if [ "${#candidates[@]}" -eq 0 ]; then
        die "Couldn't find a Paper server (a folder with server.properties and plugins/). Run again with SERVER_DIR=/path/to/server."
    elif [ "${#candidates[@]}" -gt 1 ]; then
        warn "Found more than one server:"
        printf '     %s\n' "${candidates[@]}"
        die "Run again with SERVER_DIR=<one of those>."
    fi
    SERVER_DIR="${candidates[0]}"
fi
SERVER_DIR="${SERVER_DIR%/}"
[ -f "$SERVER_DIR/server.properties" ] || die "$SERVER_DIR has no server.properties. Is that the server folder?"
say "Server folder: $SERVER_DIR"

prop() { grep -E "^$1=" "$SERVER_DIR/server.properties" 2>/dev/null | head -1 | cut -d= -f2- | tr -d '\r'; }

# ---------------------------------------------------------------- download the plugin

tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT

fetch() {
    # fetch <url>: download into $tmp and check it's a jar
    if command -v curl >/dev/null; then
        curl -fsSL --retry 3 -o "$tmp" "$1" || die "Download failed: $1"
    elif command -v wget >/dev/null; then
        wget -qO "$tmp" "$1" || die "Download failed: $1"
    else
        die "Need curl or wget."
    fi
    [ "$(head -c 2 "$tmp")" = "PK" ] || die "That download isn't a jar. Is the GitHub repo still public?"
}

place() {
    # place <name>: put $tmp in plugins/<name>.jar, replacing older copies
    rm -f "$SERVER_DIR"/plugins/"$1"*.jar
    install -m 644 "$tmp" "$SERVER_DIR/plugins/$1.jar"
    chown --reference="$SERVER_DIR/plugins" "$SERVER_DIR/plugins/$1.jar" 2>/dev/null || true
    say "Installed plugins/$1.jar"
}

mkdir -p "$SERVER_DIR/plugins"
say "Downloading FriendNPCs..."
fetch "$JAR_URL"
place FriendNPCs
if [ "$WEBCONSOLE" != "0" ]; then
    say "Downloading WebConsole..."
    fetch "$WEB_URL"
    place WebConsole
fi
# these have installers of their own; here they're only kept up to date if they're already in
for extra in XrayWatch FairTP ChestSearch; do
    if [ -f "$SERVER_DIR/plugins/$extra.jar" ]; then
        say "Updating $extra..."
        fetch "https://raw.githubusercontent.com/david112345/friendnpcs/main/dist/$extra.jar"
        place "$extra"
    fi
done

# ---------------------------------------------------------------- restart

rcon() {
    # rcon <command>: best effort, silent if RCON is off or python3 is missing
    [ "$(prop enable-rcon)" = "true" ] || return 1
    command -v python3 >/dev/null || return 1
    python3 - "$(prop rcon.port)" "$(prop rcon.password)" "$1" <<'PY' 2>/dev/null
import socket, struct, sys
port = int(sys.argv[1] or 25575); password, cmd = sys.argv[2], sys.argv[3]
s = socket.create_connection(("127.0.0.1", port), timeout=5)
def send(i, t, body):
    d = struct.pack("<ii", i, t) + body.encode() + b"\0\0"
    s.sendall(struct.pack("<i", len(d)) + d)
def recv():
    n = struct.unpack("<i", s.recv(4))[0]
    d = b""
    while len(d) < n:
        d += s.recv(n - len(d))
    return struct.unpack("<ii", d[:8])[0]
send(1, 3, password)
if recv() == -1:
    sys.exit(1)
send(2, 2, cmd)
recv()
PY
}

unit=""
if command -v systemctl >/dev/null; then
    while read -r u _; do
        [ -n "$u" ] || continue
        wd="$(systemctl show -p WorkingDirectory --value "$u" 2>/dev/null || true)"
        ex="$(systemctl show -p ExecStart --value "$u" 2>/dev/null || true)"
        if [ "${wd%/}" = "$SERVER_DIR" ] || [[ "$ex" == *"$SERVER_DIR"* ]]; then unit="$u"; break; fi
    done < <(systemctl list-units --type=service --all --no-legend --plain 2>/dev/null)
fi

if [ -n "$unit" ]; then
    if rcon "say Restarting in 10 seconds to add some new friends..."; then
        say "Warned players over RCON. Restarting in 10 seconds..."
        sleep 10
    fi
    say "Restarting $unit"
    systemctl restart "$unit"
    log="$SERVER_DIR/logs/latest.log"
    for _ in $(seq 1 90); do
        sleep 2
        if grep -q "\[FriendNPCs\] Enabling" "$log" 2>/dev/null; then break; fi
    done
    if grep -q "\[FriendNPCs\] Enabling" "$log" 2>/dev/null; then
        say "FriendNPCs is running."
        grep -E "\[FriendNPCs\].*(skin pack|WARN|ERROR)" "$log" | tail -3 || true
    else
        warn "Didn't see FriendNPCs start yet. Check $log"
    fi
else
    warn "Couldn't find a systemd service for this server, so it wasn't restarted."
    warn "Stop the server and start it again to load FriendNPCs (don't use /reload)."
    rcon "say FriendNPCs is installed. It loads on the next restart." >/dev/null || true
fi

cat <<'EOF'

Done. In game:
  /friends               hints for finding your friends
Players get a prompt for the skin pack on join. It comes through the Minecraft port; nothing to forward.
EOF

if [ "$WEBCONSOLE" != "0" ]; then
    cfg="$SERVER_DIR/plugins/WebConsole/config.yml"
    port="$(grep -E '^port:' "$cfg" 2>/dev/null | head -1 | awk '{print $2}' | tr -d '"\r' || true)"
    port="${port:-8123}"
    for _ in $(seq 1 15); do
        grep -qE '^password: *"?[^" ]' "$cfg" 2>/dev/null && break
        [ -n "$unit" ] || break
        sleep 2
    done
    pass="$(grep -E '^password:' "$cfg" 2>/dev/null | head -1 | cut -d: -f2- | sed 's/^ *//; s/^"//; s/"$//' | tr -d '\r' || true)"
    echo
    echo "Web console (live log, who's online, commands). Open it on a device on your Tailscale or home network:"
    ts="$(tailscale ip -4 2>/dev/null | head -1 || true)"
    [ -n "$ts" ] && echo "  http://$ts:$port/   (Tailscale)"
    for ip in $(hostname -I 2>/dev/null); do
        case "$ip" in
            10.*|192.168.*|172.1[6-9].*|172.2[0-9].*|172.3[01].*) echo "  http://$ip:$port/   (home network)";;
        esac
    done
    if [ -n "$pass" ]; then
        echo "  Password: $pass   (change it in game with /webconsole password <new>)"
    else
        echo "  The password is made when the server starts with it: look in $cfg"
    fi
    if command -v ufw >/dev/null && ufw status 2>/dev/null | grep -q "Status: active"; then
        echo "  ufw is on. If the page doesn't load:  ufw allow in on tailscale0 to any port $port proto tcp"
    fi
fi
