#!/usr/bin/env python3
"""Release guard. Fails (exit 1) unless the built APK matches apps.guard.json.
Usage: release-guard.py --app nova --apk signed.apk [--published-vc N] [--input-package P] [--out guard-result.json]
       release-guard.py --app nova --apk signed.apk --print     (show package, versionCode, cert; no checks)
Needs aapt2 and apksigner from Android build-tools (ANDROID_HOME/build-tools/34.0.0)."""
import argparse, json, os, re, subprocess, sys

def tool(name):
    base = os.path.join(os.environ.get("ANDROID_HOME", ""), "build-tools", "34.0.0", name)
    return base if os.path.exists(base) else name

def facts(apk):
    badging = subprocess.run([tool("aapt2"), "dump", "badging", apk], capture_output=True, text=True, check=True).stdout
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)'", badging)
    if not m:
        sys.exit("GUARD FAIL: cannot read package/versionCode from APK")
    certs = subprocess.run([tool("apksigner"), "verify", "--print-certs", apk], capture_output=True, text=True)
    if certs.returncode != 0:
        sys.exit("GUARD FAIL: apksigner verify failed: " + certs.stderr.strip()[:200])
    sha = re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", certs.stdout, re.I)
    return m.group(1), int(m.group(2)), sorted(s.lower() for s in sha)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--app", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--guard", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "apps.guard.json"))
    ap.add_argument("--published-vc", type=int)
    ap.add_argument("--input-package")
    ap.add_argument("--out")
    ap.add_argument("--print", action="store_true")
    a = ap.parse_args()
    pkg, vc, certs = facts(a.apk)
    print(f"APK package={pkg} versionCode={vc} cert_sha256={','.join(certs)}")
    if a.print:
        return
    allg = json.load(open(a.guard))["apps"]
    if a.app == "auto":
        hit = [k for k, x in allg.items() if x.get("package") == pkg]
        if not hit:
            print("GUARD SKIP: no entry in apps.guard.json for package " + pkg)
            return
        a.app = hit[0]
    g = allg[a.app]
    errs = []
    if pkg != g["package"]:
        errs.append(f"package {pkg} != recorded {g['package']}")
    if a.input_package and a.input_package != g["package"]:
        errs.append(f"dispatch package_name {a.input_package} != recorded {g['package']}")
    if not g.get("cert_sha256"):
        errs.append("cert_sha256 not recorded in guard file (fail closed)")
    elif certs != [g["cert_sha256"].lower()]:
        errs.append(f"signing cert {certs} != recorded {g['cert_sha256']}")
    if a.published_vc is None:
        errs.append("published versionCode not supplied (fail closed)")
    elif vc <= a.published_vc:
        errs.append(f"versionCode {vc} is not higher than published {a.published_vc}")
    res = {"app": a.app, "package": pkg, "versionCode": vc, "cert_sha256": certs, "ok": not errs, "errors": errs}
    if a.out:
        json.dump(res, open(a.out, "w"), indent=1)
    if errs:
        print("GUARD FAIL:\n  " + "\n  ".join(errs))
        sys.exit(1)
    print("GUARD OK")

main()
