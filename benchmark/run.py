#!/usr/bin/env python3
"""Time an installed keyboard from the outside, on one connected device.

  run.py <ime-package> <keymap.txt> <label> <out-dir>

keymap.txt holds "key,x,y;key,x,y" in screen pixels. Needs a rooted (userdebug) emulator, because
allocations and process kills are read from outside the keyboard.
"""
import json, re, subprocess, sys, time

pkg, keymap, label, out = sys.argv[1:5]
ime = pkg + "/com.parakey.keyboard.ParakeyImeService"
keys = open(keymap).read().strip()

def sh(*a, timeout=90):
    return subprocess.run(["adb", "shell", " ".join(a)], capture_output=True, text=True, timeout=timeout).stdout

def bench(mode, **kw):
    args = " ".join(f"-e {k} '{v}'" for k, v in {"mode": mode, "keys": keys, **kw}.items())
    text = sh("am instrument -w -r", args, "com.parakey.bench/.Bench")
    return dict(re.findall(r"INSTRUMENTATION_RESULT: (\w+)=(.*)", text))

def pid(): return sh("pidof", pkg).strip()

def cpu():
    """Nanoseconds each of the keyboard's busy threads has run for. Barely affected by what else is running."""
    out = {}
    for line in sh(f"for t in /proc/{pid()}/task/*; do echo $(cat $t/comm | tr -d ' ') $(cat $t/schedstat); done").splitlines():
        f = line.split()
        if len(f) >= 4:
            name = "render" if f[0] == "RenderThread" else "main" if pkg.startswith(f[0]) or f[0] in pkg else "other"
            out[name] = out.get(name, 0) + int(f[1])
    return out

def allocated():
    """ART prints lifetime allocation, in whole megabytes, into its SIGQUIT trace."""
    before = set(sh("ls /data/anr").split())
    sh("kill -3", pid())
    for _ in range(20):
        time.sleep(.3)
        new = set(sh("ls /data/anr").split()) - before
        if new:
            time.sleep(.5)
            b = re.search(r"Total bytes allocated (\d+)(KB|MB|GB|B)", sh("cat /data/anr/" + sorted(new)[-1]))
            return b and int(b[1]) * {"B": 1 / 1024, "KB": 1, "MB": 1024, "GB": 1048576}[b[2]]
    return None

def frames():
    t = sh("dumpsys gfxinfo", pkg)
    g = lambda p: (re.search(p, t) or [None, None])[1]
    return {"frames": g(r"Total frames rendered: (\d+)"), "janky": g(r"Janky frames: (\d+ \([\d.]+%\))"),
            "p50": g(r"50th percentile: (\d+)ms"), "p90": g(r"90th percentile: (\d+)ms"),
            "p95": g(r"95th percentile: (\d+)ms"), "p99": g(r"99th percentile: (\d+)ms")}

sh("ime enable", ime); sh("ime set", ime)
res = {"label": label, "package": pkg, "load": subprocess.getoutput("uptime").split("averages:")[-1].strip()}
bench("open", n=1)
res["open"] = bench("open", n=8)
bench("type", n=1)                      # warm up
sh("dumpsys gfxinfo", pkg, "reset")
a = allocated()
c = cpu()
r = res["type"] = bench("type", n=2)
d = cpu()
b = allocated()
res["frames"] = frames()
n = sum(int(re.search(r"n=(\d+)", r[k])[1]) for k in ("letter_ms", "space_ms"))
res["cpu_ms_per_key"] = {k: round((d[k] - c.get(k, 0)) / 1e6 / n, 2) for k in d}
if a and b: res["alloc_kb_per_key"] = round((b - a) / n)
if "swipe" in sys.argv[5:]:
    res["swipe"] = bench("swipe", n=2, text="hello_there_people_message_phone_about_think_great")
print(json.dumps(res, indent=1))
open(f"{out}/{label}.json", "w").write(json.dumps(res, indent=1))
