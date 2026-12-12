#!/usr/bin/env bash
set -euo pipefail
mkdir -p ui-artifacts
PKG=dev.axiom.launcher
adb install -r "$1"
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" | tee ui-artifacts/debug-start.txt
grep -q '^Status: ok' ui-artifacts/debug-start.txt
python3 - <<'PY'
import subprocess,time,re,xml.etree.ElementTree as ET
from pathlib import Path
import zlib,struct
pkg="dev.axiom.launcher"
def adb(*args,check=True):
    return subprocess.run(["adb",*args],check=check,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45).stdout
def shell(*args): return adb("shell",*args).decode().strip()
def until(fn,timeout=40):
    end=time.monotonic()+timeout
    error=None
    while time.monotonic()<end:
        try:
            value=fn()
            if value: return value
        except Exception as e: error=e
        time.sleep(1)
    raise RuntimeError(f"Condition failed: {error}")
def active():
    x=shell("run-as",pkg,"cat","files/worlds/active")
    return x if re.fullmatch(r"[a-f0-9-]{36}",x) else None
def snapshot(id):
    data=adb("exec-out","run-as",pkg,"cat",f"files/worlds/{id}.ax")
    assert len(data)>20 and struct.unpack(">Q",data[:8])[0]==zlib.crc32(data[8:]),"snapshot checksum"
    return data
def find_text(label,prefix=False):
    adb("shell","uiautomator","dump","/sdcard/axiom-window.xml")
    xml=adb("exec-out","cat","/sdcard/axiom-window.xml")
    for n in ET.fromstring(xml).iter("node"):
        values=(n.get("text",""),n.get("content-desc",""))
        if any((v.startswith(label) if prefix else (v==label or label in v.splitlines())) for v in values):
            coords=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
            if len(coords)==4 and coords[2]>coords[0] and coords[3]>coords[1]:
                return (str((coords[0]+coords[2])//2),str((coords[1]+coords[3])//2))
def tap(label,prefix=False):
    point=until(lambda:find_text(label,prefix),60)
    shell("input","tap",*point);time.sleep(.7)
def shot(name):
    Path("ui-artifacts",name+".png").write_bytes(adb("exec-out","screencap","-p"))
first=until(active)
snapshot(first)
shot("home")
tap("Космос")
tap("Время")
tap("Пауза")
tap("Мир")
tap("Сохранить")
time.sleep(2)
saved=snapshot(first)
adb("shell","am","force-stop",pkg)
adb("shell","am","start","-W","-n",pkg+"/.MainActivity")
assert until(active)==first
snapshot(first)
tap("Космос")
tap("Новая вселенная")
tap("Создать")
second=until(lambda: (x if (x:=active())!=first else None))
assert second!=first
snapshot(first);snapshot(second)
shot("new-world")
Path("ui-artifacts","world-check.txt").write_text(f"initial={first}\nnew={second}\nCRC verified for both\n")
PY
adb shell dumpsys gfxinfo "$PKG" > ui-artifacts/debug-frame-timing.txt
adb shell dumpsys meminfo "$PKG" > ui-artifacts/debug-memory.txt
adb logcat -d -s AndroidRuntime:E > ui-artifacts/debug-runtime.log
if grep -q 'FATAL EXCEPTION' ui-artifacts/debug-runtime.log; then cat ui-artifacts/debug-runtime.log; exit 1; fi
adb uninstall "$PKG"
adb install "$2"
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" | tee ui-artifacts/optimized-start.txt
grep -q '^Status: ok' ui-artifacts/optimized-start.txt
sleep 3
adb shell pidof "$PKG"
adb exec-out screencap -p > ui-artifacts/optimized-home.png
adb shell dumpsys gfxinfo "$PKG" > ui-artifacts/optimized-frame-timing.txt
adb logcat -d -s AndroidRuntime:E > ui-artifacts/optimized-runtime.log
if grep -q 'FATAL EXCEPTION' ui-artifacts/optimized-runtime.log; then cat ui-artifacts/optimized-runtime.log; exit 1; fi
