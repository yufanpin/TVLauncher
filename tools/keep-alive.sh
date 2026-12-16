#!/bin/bash
# MuMu TVLauncher 后台访问守护脚本（长期运行）
#
# 解决：ADB daemon 重启 / 模拟器掉线会导致 forward 规则丢失，
#       浏览器就访问不了 http://127.0.0.1:18080/admin。
#       本脚本每 5 秒检测一次，自动重连设备、重建转发、验证 HTTP 可用。
#
# 用法：
#   前台运行：  bash tools/keep-alive.sh
#   后台运行：  nohup bash tools/keep-alive.sh > /dev/null 2>&1 &
#   指定日志：  bash tools/keep-alive.sh /path/to/log
#   停止：      pkill -f keep-alive.sh

ADB="C:/Users/yu/Desktop/platform-tools/adb.exe"
DEVICE="127.0.0.1:7555"
LOCAL_PORT=18080
DEVICE_PORT=8080
INTERVAL=${KEEPALIVE_INTERVAL:-5}
LOG="${1:-}"

log() {
  local msg="[$(date '+%Y-%m-%d %H:%M:%S')] $1"
  if [ -n "$LOG" ]; then
    echo "$msg" >> "$LOG"
  else
    echo "$msg"
  fi
}

# 确保 adb daemon 活着
ensure_daemon() {
  if ! "$ADB" devices >/dev/null 2>&1; then
    "$ADB" kill-server >/dev/null 2>&1
    "$ADB" start-server >/dev/null 2>&1
    log "ADB daemon 已重启"
  fi
}

# 确保设备已连接
ensure_device() {
  if ! "$ADB" devices | grep -q "^${DEVICE}[[:space:]]*device"; then
    "$ADB" connect "$DEVICE" >/dev/null 2>&1
    sleep 2
    if "$ADB" devices | grep -q "^${DEVICE}[[:space:]]*device"; then
      log "设备 $DEVICE 已重连"
    fi
  fi
}

# 确保应用进程存活（掉线重启后应用可能被杀）
ensure_app() {
  if ! "$ADB" -s "$DEVICE" shell "pidof com.yufanpin.tvlauncher" 2>/dev/null | grep -q '[0-9]'; then
    "$ADB" -s "$DEVICE" shell am start -n com.yufanpin.tvlauncher/.MainActivity >/dev/null 2>&1
    log "应用未运行，已拉起"
    sleep 4
  fi
}

# 确保转发规则存在
ensure_forward() {
  if ! "$ADB" -s "$DEVICE" forward --list 2>/dev/null | grep -q "tcp:${LOCAL_PORT}[[:space:]]*tcp:${DEVICE_PORT}"; then
    "$ADB" -s "$DEVICE" forward "tcp:${LOCAL_PORT}" "tcp:${DEVICE_PORT}" >/dev/null 2>&1
    log "已重建转发 tcp:$LOCAL_PORT -> tcp:$DEVICE_PORT"
  fi
}

# HTTP 健康检查（真正验证浏览器能否访问）
http_ok() {
  local code
  code=$(curl -s -m 5 -o /dev/null -w "%{http_code}" "http://127.0.0.1:${LOCAL_PORT}/api/ping" 2>/dev/null)
  [ "$code" = "200" ]
}

log "守护启动：设备=$DEVICE 转发=$LOCAL_PORT->$DEVICE_PORT 间隔=${INTERVAL}s"

fail_count=0
while true; do
  ensure_daemon
  ensure_device

  if "$ADB" devices | grep -q "^${DEVICE}[[:space:]]*device"; then
    ensure_app
    ensure_forward

    if ! http_ok; then
      fail_count=$((fail_count+1))
      # 连续 3 次 HTTP 失败才强制重建（避免偶发抖动误判）
      if [ "$fail_count" -ge 3 ]; then
        log "HTTP 连续失败，强制清理并重建转发"
        "$ADB" -s "$DEVICE" forward --remove "tcp:${LOCAL_PORT}" >/dev/null 2>&1
        ensure_forward
        # 服务端可能僵死，重启应用
        "$ADB" -s "$DEVICE" shell am force-stop com.yufanpin.tvlauncher >/dev/null 2>&1
        "$ADB" -s "$DEVICE" shell am start -n com.yufanpin.tvlauncher/.MainActivity >/dev/null 2>&1
        log "已重启应用服务"
        fail_count=0
      fi
    else
      if [ "$fail_count" -gt 0 ]; then
        log "HTTP 恢复正常"
        fail_count=0
      fi
    fi
  fi

  sleep "$INTERVAL"
done
