#!/usr/bin/env bash
# Process control script. Every project's bin/app.sh is this file, and mvn package ships it with conf.
# The app directory is the parent of this script's bin. No arguments or config are required. The same command runs from any directory, by hand or from the admin server.
#
# App directory layout:
#   bin/app.sh             this script
#   conf/                  config, first on the classpath. conf/jvm.options is JVM arguments, one per line. Lines starting with # and blank lines are ignored. The file may be absent.
#   lib/                   jars. Exactly one jar has Main-Class in its MANIFEST. lib/extra/ is also on the classpath.
#   excel/                 optional
#   logs/                  logs written by the process. console.log is the console of the last start (read it when the JVM fails to start).
#   app.pid                pid while running
#   backup/<time>/         bin, lib, conf, excel taken before deploy or rollback
#   backup-conf/<time>/    previous file before an online config change
#
# Start command: cd <app dir> && java <jvm.options> -Dhost.app.dir=<app dir> -cp conf:lib/*:lib/extra/* <Main-Class>
# -Dhost.app.dir checks that the process in app.pid is this app.
#
# Usage: bin/app.sh <command> [args]
#   start | stop | restart | status
#   log [server.log|error.log|console.log] [lines]
#   deploy <app dir> [--overwrite-conf] [--keep N]   run inside the unpacked package to publish it into the app directory
#   backups
#   rollback <backup name>
#   conf-list | conf-get <file under conf> | conf-put <file under conf> (body is read from stdin)
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$APP_DIR"
PID_FILE="$APP_DIR/app.pid"
MARKER="-Dhost.app.dir=$APP_DIR"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
START_CHECK_SECONDS="${START_CHECK_SECONDS:-3}"
STOP_TIMEOUT="${STOP_TIMEOUT:-30}"
KILL_TIMEOUT=10
BACKUP_KEEP_DEFAULT=3
CONF_MAX_SIZE=1048576
LOG_FILES="server.log error.log console.log"
# Directories replaced and backed up on deploy and rollback
PACKAGE_DIRS="bin lib conf excel"

fail() {
  echo "$*" >&2
  exit 1
}

# ---------------------------------------------------------------- process

# Print the pid when <dir>/app.pid is running and its command line is marked with that directory. Default dir is this app.
running_pid() {
  local dir="${1:-$APP_DIR}" pid args
  [ -f "$dir/app.pid" ] || return 1
  pid="$(tr -dc '0-9' < "$dir/app.pid")"
  [ -n "$pid" ] || return 1
  args="$(ps -ww -o args= -p "$pid" 2>/dev/null)" || return 1
  case "$args" in *"-Dhost.app.dir=$dir "*) echo "$pid" ;; *) return 1 ;; esac
}

# Wait at most $2 seconds. Return 0 when the process in <dir> has exited.
wait_exit() {
  local i
  for ((i = 0; i < $2 * 5; i++)); do
    running_pid "$1" >/dev/null || return 0
    sleep 0.2
  done
  return 1
}

# Find Main-Class in directory $1: exactly one jar under lib (not lib/extra) has Main-Class in its MANIFEST.
main_class() {
  local dir="$1" jar class found="" count=0
  command -v unzip >/dev/null 2>&1 || fail "unzip is required to read Main-Class"
  for jar in "$dir"/lib/*.jar; do
    [ -f "$jar" ] || continue
    class="$({ unzip -p "$jar" META-INF/MANIFEST.MF 2>/dev/null || true; } | tr -d '\r' | sed -n 's/^Main-Class: *//p')"
    if [ -n "$class" ]; then
      found="$found $class"
      count=$((count + 1))
    fi
  done
  [ "$count" -eq 1 ] || fail "lib must contain exactly one jar with Main-Class, found $count: ${found:- none}"
  echo "${found# }"
}

cmd_start() {
  local pid main line
  if pid="$(running_pid)"; then
    echo "already running, pid=$pid"
    return 0
  fi
  ls lib/*.jar >/dev/null 2>&1 || fail "not deployed: no jar under $APP_DIR/lib"
  command -v "$JAVA" >/dev/null 2>&1 || fail "java not found ($JAVA): install java on this host, or set JAVA_HOME"
  main="$(main_class "$APP_DIR")"
  local cmd=("$JAVA")
  if [ -f conf/jvm.options ]; then
    while IFS= read -r line || [ -n "$line" ]; do
      line="$(printf '%s' "$line" | tr -d '\r' | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//')"
      case "$line" in '' | '#'*) continue ;; esac
      cmd+=("$line")
    done < conf/jvm.options
  fi
  cmd+=("$MARKER" -cp "conf:lib/*:lib/extra/*" "$main")
  mkdir -p logs
  echo "starting: ${cmd[*]}"
  # setsid starts a new session so SSH disconnect and terminal exit do not stop the process. Use nohup when setsid is missing (macOS).
  if command -v setsid >/dev/null 2>&1; then
    setsid "${cmd[@]}" < /dev/null > logs/console.log 2>&1 &
  else
    nohup "${cmd[@]}" < /dev/null > logs/console.log 2>&1 &
  fi
  echo $! > "$PID_FILE"
  sleep "$START_CHECK_SECONDS"
  if pid="$(running_pid)"; then
    echo "started, pid=$pid"
    return 0
  fi
  rm -f "$PID_FILE"
  echo "process exited within $START_CHECK_SECONDS seconds of start, last 30 lines of logs/console.log:" >&2
  tail -n 30 logs/console.log >&2 || true
  exit 1
}

# Stop the app in <dir>. Default dir is this app.
cmd_stop() {
  local dir="${1:-$APP_DIR}" pid
  if ! pid="$(running_pid "$dir")"; then
    rm -f "$dir/app.pid"
    echo "not running"
    return 0
  fi
  echo "stopping, pid=$pid"
  kill -TERM "$pid" 2>/dev/null || true
  if ! wait_exit "$dir" "$STOP_TIMEOUT"; then
    echo "still running after $STOP_TIMEOUT seconds, killing"
    kill -KILL "$pid" 2>/dev/null || true
    wait_exit "$dir" "$KILL_TIMEOUT" || fail "could not kill process $pid"
  fi
  rm -f "$dir/app.pid"
  echo "stopped"
}

# One key=value per line: deployed, running. While running, also pid and elapsed (seconds).
cmd_status() {
  local pid
  if ls lib/*.jar >/dev/null 2>&1; then echo "deployed=1"; else echo "deployed=0"; fi
  if ! pid="$(running_pid)"; then
    echo "running=0"
    return 0
  fi
  echo "running=1"
  echo "pid=$pid"
  echo "elapsed=$(ps -o etimes= -p "$pid" 2>/dev/null | tr -d ' ')"
}

# ---------------------------------------------------------------- logs

cmd_log() {
  local file="${1:-server.log}" lines="${2:-200}"
  case " $LOG_FILES " in *" $file "*) ;; *) fail "can only view $LOG_FILES" ;; esac
  case "$lines" in '' | *[!0-9]*) fail "invalid line count: $lines" ;; esac
  [ -f "logs/$file" ] || return 0
  tail -c 1048576 "logs/$file" | tail -n "$lines"
}

# ---------------------------------------------------------------- deploy, rollback

# Create backup/<time> in the current directory (wait until the next second if that name exists) and print the path.
new_backup_dir() {
  local name
  mkdir -p backup
  name="$(date +%Y%m%d-%H%M%S)"
  while [ -e "backup/$name" ]; do
    sleep 1
    name="$(date +%Y%m%d-%H%M%S)"
  done
  mkdir "backup/$name"
  echo "$PWD/backup/$name"
}

prune_backups() {
  local keep="$1" old
  [ -d backup ] || return 0
  ls -1 backup | grep -E '^[0-9]{8}-[0-9]{6}$' | sort -r | tail -n +$((keep + 1)) | while read -r old; do
    rm -rf "backup/$old"
    echo "removed old backup $old"
  done || true
}

# Copy the directories listed in $2 from backup directory $1 back into the current directory. Used to restore a failed replace.
restore_from() {
  local from="$1" name
  for name in $2; do
    if [ -e "$from/$name" ]; then
      rm -rf "./$name"
      mv "$from/$name" "./$name"
    fi
  done
}

# Run inside the unpacked package (APP_DIR is that package) and publish its bin, lib, conf, and excel into <app dir>.
cmd_deploy() {
  local target="" overwrite_conf=0 keep="$BACKUP_KEEP_DEFAULT"
  while [ $# -gt 0 ]; do
    case "$1" in
      --overwrite-conf) overwrite_conf=1 ;;
      --keep) keep="${2:-}"; shift ;;
      *) target="$1" ;;
    esac
    shift
  done
  [ -n "$target" ] || fail "usage: inside the unpacked package, run bin/app.sh deploy <app dir> [--overwrite-conf] [--keep N]"
  case "$target" in /*) ;; *) fail "app directory must be an absolute path: $target" ;; esac
  case "$keep" in '' | *[!0-9]* | 0) fail "--keep must be a positive integer" ;; esac
  mkdir -p "$target"
  target="$(cd "$target" && pwd -P)"
  [ "$target" != "$APP_DIR" ] || fail "run deploy inside the unpacked package, not inside the app directory"

  # Confirm the new package can start before stopping the old one.
  local main
  main="$(main_class "$APP_DIR")"
  echo "Main-Class：$main"

  cd "$target"
  local replace="" name
  for name in $PACKAGE_DIRS; do
    [ -e "$APP_DIR/$name" ] || continue
    if [ "$name" = conf ] && [ -d conf ] && [ "$overwrite_conf" != 1 ]; then continue; fi
    replace="$replace $name"
  done
  echo "replacing: $replace"

  local running=0
  if running_pid "$target" >/dev/null; then
    running=1
    echo "== stop"
    cmd_stop "$target"
  fi

  echo "== backup and replace"
  local backup moved=""
  backup="$(new_backup_dir)"
  for name in $PACKAGE_DIRS; do
    [ -e "$name" ] || continue
    case " $replace " in
      *" $name "*) ;;
      *) cp -a "$name" "$backup/$name" ;;  # Keep a copy of directories that are not replaced, so rollback can restore the whole set.
    esac
  done
  local failed=0
  for name in $replace; do
    if [ -e "$name" ]; then
      mv "$name" "$backup/$name" || { failed=1; break; }
    fi
    moved="$moved $name"
    mv "$APP_DIR/$name" "./$name" || { failed=1; break; }
  done
  if [ "$failed" = 1 ]; then
    echo "replace failed, restoring the previous version" >&2
    restore_from "$backup" "$moved"
    rm -rf "$backup"
    if [ "$running" = 1 ]; then bash "$target/bin/app.sh" start; fi
    exit 1
  fi
  if rmdir "$backup" 2>/dev/null; then
    echo "first deploy, nothing previous to back up"
  else
    echo "previous version saved as $(basename "$backup"): $(ls -1 "$backup" | tr '\n' ' ')"
    prune_backups "$keep"
  fi

  if [ "$running" = 1 ]; then
    echo "== start"
    bash "$target/bin/app.sh" start
  else
    echo "was not running before deploy, not starting"
  fi
}

cmd_backups() {
  [ -d backup ] || return 0
  ls -1 backup | grep -E '^[0-9]{8}-[0-9]{6}$' | sort -r || true
}

cmd_rollback() {
  local name="${1:-}" from
  echo "$name" | grep -qE '^[0-9]{8}-[0-9]{6}$' || fail "invalid backup name: $name"
  from="$APP_DIR/backup/$name"
  [ -d "$from" ] || fail "backup not found: $name"
  ls "$from"/lib/*.jar >/dev/null 2>&1 || fail "backup $name has no lib/*.jar"

  local running=0
  if running_pid >/dev/null; then
    running=1
    echo "== stop"
    cmd_stop
  fi

  echo "== restoring $name"
  local now dir
  now="$(new_backup_dir)"
  for dir in $PACKAGE_DIRS; do
    [ -e "$from/$dir" ] || continue
    if [ -e "$dir" ]; then mv "$dir" "$now/$dir"; fi
    mv "$from/$dir" "$APP_DIR/$dir"
  done
  rm -rf "$from"
  echo "restored $name, the replaced version is saved as $(basename "$now")"

  if [ "$running" = 1 ]; then
    echo "== start"
    bash "$APP_DIR/bin/app.sh" start  # use the restored bin/app.sh
  else
    echo "was not running before rollback, not starting"
  fi
}

# ---------------------------------------------------------------- config

# Relative path under conf: letters, digits, _ . - /. No . or .. segments.
check_conf_file() {
  local file="$1"
  echo "$file" | grep -qE '^[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*$' || fail "invalid file name: $file"
  case "/$file/" in */./* | */../*) fail "invalid file name: $file" ;; esac
}

cmd_conf_list() {
  [ -d conf ] || return 0
  (cd conf && find . -type f | sed 's#^\./##' | sort)
}

cmd_conf_get() {
  local file="${1:-}"
  check_conf_file "$file"
  [ -f "conf/$file" ] || fail "file not found: conf/$file"
  [ "$(wc -c < "conf/$file" | tr -d ' ')" -le "$CONF_MAX_SIZE" ] || fail "file is over 1MB and cannot be viewed online: conf/$file"
  cat "conf/$file"
}

# Back up the old file under backup-conf/<time>/, write the new content to a temp file, then replace.
cmd_conf_put() {
  local file="${1:-}" tmp backup
  check_conf_file "$file"
  mkdir -p "conf/$(dirname "$file")"
  tmp="conf/$file.uploading"
  head -c $((CONF_MAX_SIZE + 1)) > "$tmp"
  if [ "$(wc -c < "$tmp" | tr -d ' ')" -gt "$CONF_MAX_SIZE" ]; then
    rm -f "$tmp"
    fail "file must not exceed 1MB"
  fi
  if [ -f "conf/$file" ]; then
    backup="backup-conf/$(date +%Y%m%d-%H%M%S)"
    case "$file" in */*) backup="$backup/$(dirname "$file")" ;; esac
    mkdir -p "$backup"
    cp -p "conf/$file" "$backup/"
    echo "previous file saved to $backup/$(basename "$file")"
  fi
  mv -f "$tmp" "conf/$file"
  echo "saved conf/$file"
}

# ---------------------------------------------------------------- entry

command="${1:-}"
[ $# -gt 0 ] && shift
case "$command" in
  start) cmd_start ;;
  stop) cmd_stop ;;
  restart) cmd_stop; cmd_start ;;
  status) cmd_status ;;
  log) cmd_log "$@" ;;
  deploy) cmd_deploy "$@" ;;
  backups) cmd_backups ;;
  rollback) cmd_rollback "$@" ;;
  conf-list) cmd_conf_list ;;
  conf-get) cmd_conf_get "$@" ;;
  conf-put) cmd_conf_put "$@" ;;
  *) fail "usage: bin/app.sh start|stop|restart|status|log|deploy|backups|rollback|conf-list|conf-get|conf-put" ;;
esac
