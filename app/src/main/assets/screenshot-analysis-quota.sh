#!/system/bin/sh

operation=$1
expected_uid=$2
enabled_flag=$3
stable_interval=${4:-0.5}
case "$stable_interval" in
    0.5) relaxed_interval=1 ;;
    1) relaxed_interval=2 ;;
    *) exit 2 ;;
esac
target=com.samsung.android.app.smartcapture:ondemandscreenshotworker
cpu_mount=/dev/cpuctl
period=20000
current_group=
stock_group=
current_path=
pending_group=

case "$expected_uid" in
    ''|*[!0-9]*) exit 2 ;;
esac
[ "$expected_uid" -ge 10000 ] || exit 2

read_process_start() {
    process_start_value=
    IFS= read -r stat_line < "/proc/$1/stat" || return 1
    # プロセス名には空白や括弧が入るため、最後の閉じ括弧の後から数える。
    set -- ${stat_line##*\) }
    [ "$#" -ge 20 ] || return 1
    shift 19
    process_start_value="$1"
}

legacy_shell_matches() {
    IFS= read -r -d '' executable &&
        IFS= read -r -d '' script_option &&
        IFS= read -r -d '' separator &&
        IFS= read -r -d '' worker_pid &&
        IFS= read -r -d '' worker_uid &&
        IFS= read -r -d '' worker_flag &&
        ! IFS= read -r -d '' extra &&
        [ "$executable" = sh ] && [ "$script_option" = -s ] &&
        [ "$separator" = -- ] && [ "$worker_uid" = "$expected_uid" ] &&
        [ "$worker_flag" = "$enabled_flag" ]
}

recover_legacy_readers() {
    # 旧スクリプトが待機中の tr を終了させ、元のワーカーが生きていれば
    # 終了時の処理で純正の CPU グループに戻す。
    ps -A -o PID,PPID,UID,NAME | while read -r reader parent uid name; do
        [ "$uid" = 0 ] && [ "$name" = tr ] || continue
        read_process_start "$reader" 2>/dev/null || continue
        reader_start="$process_start_value"
        input="$(readlink "/proc/$reader/fd/0" 2>/dev/null)" || continue
        [ "$(readlink "/proc/$parent/exe" 2>/dev/null)" = /system/bin/sh ] || continue
        legacy_shell_matches 2>/dev/null < "/proc/$parent/cmdline" || continue
        case "$worker_pid" in ''|*[!0-9]*) continue ;; esac
        [ "$input" = "/proc/$worker_pid/cmdline" ] || continue
        read_process_start "$reader" 2>/dev/null || continue
        [ "$process_start_value" = "$reader_start" ] || continue
        if kill -TERM "$reader" 2>/dev/null; then printf '%s\n' "$reader"; fi
    done
}

if [ "$operation" = --recover-legacy ]; then
    recover_legacy_readers
    exit
fi

pid=$operation
case "$pid" in
    ''|*[!0-9]*) exit 2 ;;
esac
[ "$pid" -gt 1 ] || exit 2
[ -f "$enabled_flag" ] && [ -f "$cpu_mount/cpu.cfs_quota_us" ] || exit 2

read_cpu_group() {
    cpu_group_value=
    while IFS=: read -r _ controllers path; do
        if [ "$controllers" = cpu ]; then
            cpu_group_value="$path"
            return 0
        fi
    done < "/proc/$pid/cgroup"
    return 1
}

worker_start_matches() {
    read_process_start "$pid" && [ "$process_start_value" = "$start" ]
}

read_worker_group() {
    worker_start_matches && read_cpu_group
}

worker_matches() {
    worker_start_matches 2>/dev/null &&
        [ "$(awk '/^Uid:/{print $2; exit}' "/proc/$pid/status" 2>/dev/null)" = "$expected_uid" ] &&
        timeout -s KILL 0.2 sh -c '
            IFS= read -r -d "" name < "/proc/$1/cmdline" && [ "$name" = "$2" ]
        ' sh "$pid" "$target" &&
        worker_start_matches 2>/dev/null
}

read_process_start "$pid" || exit 2
start="$process_start_value"
case "$start" in ''|*[!0-9]*) exit 2 ;; esac
worker_matches || exit 2
group_name="gct-screenshot-analysis-${pid}-${start}"
cores="$(awk -F, '{for (i=1;i<=NF;i++) { n=split($i,a,"-"); total+=n==2?a[2]-a[1]+1:1 }} END {print total+0}' /sys/devices/system/cpu/online)"
[ "$cores" -ge 1 ] || exit 2
quota=$((period * cores / 10))

cleanup() {
    if [ -n "$pending_group" ]; then
        if read_worker_group 2>/dev/null &&
            [ "$cpu_group_value" = "${pending_group#"$cpu_mount"}" ]; then
            printf '%s\n' "$pid" > "$parent/cgroup.procs"
        fi
        rmdir "$pending_group" 2>/dev/null || :
    fi
    if [ -n "$current_group" ]; then
        if read_worker_group 2>/dev/null && [ "$cpu_group_value" = "$current_path" ]; then
            printf '%s\n' "$pid" > "$stock_group/cgroup.procs"
        fi
        rmdir "$current_group" 2>/dev/null || :
    fi
}
trap cleanup EXIT
trap 'exit 0' HUP INT TERM PIPE

attach() {
    [ -f "$enabled_flag" ] && worker_matches || return 1
    case "$1" in /*) ;; *) return 1 ;; esac
    parent="$(realpath "$cpu_mount$1")" || return 1
    case "$parent" in "$cpu_mount"|"$cpu_mount"/*) ;; *) return 1 ;; esac
    pending_group="$parent/$group_name"
    mkdir "$pending_group" || { pending_group=; return 1; }
    printf '%s\n' "$period" > "$pending_group/cpu.cfs_period_us" || return 1
    printf '%s\n' "$quota" > "$pending_group/cpu.cfs_quota_us" || return 1
    printf '%s\n' "$pid" > "$pending_group/cgroup.procs" || return 1
    previous_group="$current_group"
    current_group="$pending_group"
    current_path="${current_group#"$cpu_mount"}"
    stock_group="$parent"
    pending_group=
    if [ -n "$previous_group" ]; then rmdir "$previous_group" 2>/dev/null || :; fi
}

read_cpu_group || exit 2
attach "$cpu_group_value" || exit 2
printf 'READY %s/%s\n' "$quota" "$period"
exec >/dev/null 2>&1
# Android が処理中に CPU プロファイルを切り替えたら、
# 同じワーカーが動作中で設定も有効な間だけ新しいグループに付け直す。
fast_checks=10
stable_checks=0
while [ -f "$enabled_flag" ] && read_worker_group; do
    if [ "$cpu_group_value" != "$current_path" ]; then
        attach "$cpu_group_value" || break
        fast_checks=10
        stable_checks=0
    fi
    # 高速監視後、通常の間隔でさらに 10 回変化がなければ待機時間を倍にする。
    if [ "$fast_checks" -gt 0 ]; then
        fast_checks=$((fast_checks - 1))
        sleep 0.1
    elif [ "$stable_checks" -lt 10 ]; then
        stable_checks=$((stable_checks + 1))
        sleep "$stable_interval"
    else
        sleep "$relaxed_interval"
    fi
done
