#!/usr/bin/env bash
# Isolated local-only run. All process IDs and files below belong to this invocation.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
PYTHON=${PYTHON:-python3}
mode=${1:-test}
if [[ "$mode" != "--serve" ]]; then
    "$PYTHON" -c 'import requests, playwright, reportlab'
fi
work=$(mktemp -d /tmp/paperreader.XXXXXXXX)
printf 'Test directory: %s\n' "$work"
unset app stub db
db_admin=$(openssl rand -hex 30)
stop_instances() {
    for pid in ${app:-} ${stub:-}; do
        kill "$pid" 2>/dev/null || true
    done
    if [[ -n ${db:-} ]] && kill -0 "$db" 2>/dev/null; then
        MYSQL_PWD="$db_admin" mysqladmin --no-defaults -uroot -S "$work/socket" shutdown || echo "Check test MySQL in $work" >&2
    fi
}
trap stop_instances EXIT
read -r TEST_MYSQL_PORT STUB_PORT SERVER_PORT < <("$PYTHON" - <<'PY'
import socket
sockets=[socket.socket() for _ in range(3)]
for sock in sockets:
    sock.bind(("127.0.0.1",0))
print(*(sock.getsockname()[1] for sock in sockets))
PY
)
if [[ "$mode" == "--serve" ]]; then
    SERVER_PORT=${LOCAL_PORT:-19230}
    "$PYTHON" -c 'import socket,sys; socket.socket().bind(("127.0.0.1",int(sys.argv[1])))' "$SERVER_PORT"
fi
export TEST_MYSQL_PORT STUB_PORT SERVER_PORT
export DB_USER=reader DB_PASSWORD="$(openssl rand -hex 24)"
export DB_URL="jdbc:mysql://127.0.0.1:$TEST_MYSQL_PORT/reader?allowPublicKeyRetrieval=true&useSSL=false"
export STORAGE="$work/files" KEY_ENCRYPTION="$(openssl rand -base64 32)"
export MODEL_NAME=test MODEL_BASE_URL="http://127.0.0.1:$STUB_PORT" MODEL_TIMEOUT=3
export MODEL_API_KEY=local-stub MODEL_ENDPOINTS="$MODEL_BASE_URL" VISION_MODELS=vision
export MODEL_COMPLETIONS_PATH=/v1/chat/completions PDF_HOSTS=www.w3.org PAPERREADER_TEST=isolated
mvn clean verify >"$work/build.log" 2>&1 || { tail -40 "$work/build.log"; exit 1; }
mysqld --no-defaults --initialize-insecure --datadir="$work/mysql" >"$work/mysql.log" 2>&1
cat >"$work/start.sql" <<SQL
ALTER USER 'root'@'localhost' IDENTIFIED BY '$db_admin';
CREATE DATABASE reader;
CREATE USER 'reader'@'127.0.0.1' IDENTIFIED BY '$DB_PASSWORD';
GRANT ALL ON reader.* TO 'reader'@'127.0.0.1';
SQL
mysqld --no-defaults --datadir="$work/mysql" --socket="$work/socket" --port="$TEST_MYSQL_PORT" --pid-file="$work/mysql.pid" --init-file="$work/start.sql" --skip-name-resolve --mysqlx=OFF --bind-address=127.0.0.1 >>"$work/mysql.log" 2>&1 &
db=$!
for i in {1..80}; do
    if MYSQL_PWD="$DB_PASSWORD" mysql --no-defaults -u reader -h127.0.0.1 -P"$TEST_MYSQL_PORT" reader -e 'SELECT 1' >/dev/null 2>&1; then break; fi
    kill -0 "$db"
    sleep .5
done
"$PYTHON" tests/model_stub.py >"$work/stub.log" 2>&1 &
stub=$!
java -jar target/paper-reader-*.jar --server.address=127.0.0.1 --server.port="$SERVER_PORT" --spring.datasource.url="$DB_URL" --spring.datasource.username="$DB_USER" --spring.config.location=classpath:/application.yml >"$work/app.log" 2>&1 &
app=$!
for i in {1..80}; do
    if curl -fsS "http://127.0.0.1:$SERVER_PORT/" >/dev/null 2>&1; then break; fi
    kill -0 "$app"
    sleep .5
done
kill -0 "$app" "$db" "$stub"
if [[ "$mode" == "--serve" ]]; then
    echo "Local test model only. Open http://127.0.0.1:$SERVER_PORT/ (Ctrl+C to stop)."
    wait "$app"
    exit
fi
"$PYTHON" -u tests/integration.py
"$PYTHON" -u tests/browser.py
