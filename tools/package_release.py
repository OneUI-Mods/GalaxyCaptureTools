#!/usr/bin/env python3
"""配布用のリリース APK をビルドし、署名と内容を検証する。"""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent.parent


def run(*args, capture=False, env=None):
    return subprocess.run(
        [str(arg) for arg in args],
        cwd=ROOT,
        check=True,
        capture_output=capture,
        text=True,
        env=env,
    )


def validate(apk, aapt):
    badging = run(aapt, "dump", "badging", apk, capture=True).stdout
    if "application-debuggable" in badging:
        raise RuntimeError("Refusing to distribute a debuggable APK.")
    manifest = run(
        aapt, "dump", "xmltree", "--file", "AndroidManifest.xml", apk, capture=True
    ).stdout
    if ("io.github.libxposed.service.XposedProvider" not in manifest
            or "net.ryuya_dev.galaxycapture.XposedService" not in manifest):
        raise RuntimeError("Missing official API 102 app-side Binder provider")

    with zipfile.ZipFile(apk) as archive:
        names = set(archive.namelist())
        if any(re.fullmatch(r"META-INF/(?:MANIFEST\.MF|SIG-[^/]+|[^/]+\.(?:SF|RSA|DSA|EC))", name, re.I)
               for name in names):
            raise RuntimeError("Unexpected JAR signature metadata in release APK.")
        if "assets/xposed_init" in names:
            raise RuntimeError("Legacy module entry must not be packaged.")
        meta = "META-INF/xposed/"
        props = archive.read(meta + "module.prop").decode()
        if "minApiVersion=102" not in props or "targetApiVersion=102" not in props:
            raise RuntimeError("Expected libxposed API 102 metadata.")
        if (
            not archive.read(meta + "java_init.list").strip()
            or not archive.read(meta + "scope.list").strip()
        ):
            raise RuntimeError("Missing modern entry or scope.")
        if any(
            b"Lde/robv/android/xposed/" in archive.read(name)
            for name in names
            if name.endswith(".dex")
        ):
            raise RuntimeError("Legacy Xposed API reference in release DEX.")
        fixture = (
            any(
                name in manifest
                for name in (
                    "CaptureFixtureActivity",
                    "SecondFixtureActivity",
                    "captureaudiofixture",
                )
            )
            or any("contrast_fixture" in name for name in archive.namelist())
            or any(
                any(
                    marker in archive.read(name)
                    for marker in (
                        b"CaptureFixtureActivity",
                        b"SecondFixtureActivity",
                        b"Ldev/ryuya/fixtureaudio/",
                        b"Ldev/ryuya/captureaudiofixture/",
                    )
                )
                for name in archive.namelist()
                if name.endswith(".dex")
            )
        )
    if fixture:
        raise RuntimeError("Refusing to distribute test fixtures.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-ref", default="HEAD")
    parser.add_argument("--signing-dir", type=Path, default=ROOT / ".signing")
    parser.add_argument("--check-release-apk", type=Path)
    args = parser.parse_args()
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    build_tools = sdk / "build-tools/37.0.0"
    if args.check_release_apk:
        validate(args.check_release_apk.resolve(), build_tools / "aapt2")
        print("Release APK check passed: not debuggable, no test fixtures.")
        return
    signing = args.signing_dir.resolve()
    for name in ("release.keystore", "password"):
        if not (signing / name).is_file():
            raise RuntimeError(
                f"Missing signing material: {name}; see docs/releasing.md."
            )
    # 配布するソースとビルド対象に差分がないことを確認する。
    if run(
        "git", "ls-files", "--others", "--exclude-standard", "--", "app", capture=True
    ).stdout:
        raise RuntimeError(
            "Commit untracked application files before packaging a release."
        )
    run("git", "diff", "--exit-code", args.source_ref, "--", "app")
    env = dict(os.environ, ANDROID_HOME=str(sdk))
    run(
        ROOT / "gradlew",
        ":app:assembleRelease",
        ":app:writeRuntimeDependencyList",
        env=env,
    )
    run(sys.executable, ROOT / "tools/check_license_catalog.py")
    output = ROOT / "app/build/outputs/apk/release"
    metadata = json.loads((output / "output-metadata.json").read_text())
    if metadata["variantName"] != "release" or len(metadata["elements"]) != 1:
        raise RuntimeError("Expected one release variant APK.")
    element = metadata["elements"][0]
    version = element["versionName"]
    unsigned = output / element["outputFile"]
    validate(unsigned, build_tools / "aapt2")
    dist = ROOT / "dist"
    dist.mkdir(exist_ok=True)
    apk = dist / f"GalaxyCaptureTools-{version}-release.apk"
    source = (
        dist / f'GalaxyCaptureTools-{version.removesuffix("-experimental")}-source.zip'
    )
    sums = dist / f'SHA256SUMS-{version.removesuffix("-experimental")}.txt'
    with tempfile.TemporaryDirectory(prefix="galaxybar-release-") as temp:
        aligned = Path(temp) / "aligned.apk"
        signed = Path(temp) / "signed.apk"
        run(build_tools / "zipalign", "-P", "16", "-f", "4", unsigned, aligned)
        run(
            build_tools / "apksigner",
            "sign",
            "--ks",
            signing / "release.keystore",
            "--ks-key-alias",
            "galaxycapture-release",
            "--ks-pass",
            f'file:{signing / "password"}',
            "--v1-signing-enabled",
            "false",
            "--v2-signing-enabled",
            "false",
            "--v3-signing-enabled",
            "true",
            "--v4-signing-enabled",
            "false",
            "--debuggable-apk-permitted",
            "false",
            "--out",
            signed,
            aligned,
        )
        verification = run(
            build_tools / "apksigner",
            "verify",
            "--verbose",
            "--print-certs",
            signed,
            capture=True,
        ).stdout
        certificates = re.findall(
            r"certificate SHA-256 digest: ([0-9a-f]+)", verification
        )
        if certificates != [
            "3c18719ba633ed0e891d8dca62053c849986156fd10410bd5f0115113ffa6075"
        ]:
            raise RuntimeError(
                "Release signing certificate does not match the published application."
            )
        run(build_tools / "zipalign", "-c", "-P", "16", "4", signed)
        validate(signed, build_tools / "aapt2")
        shutil.copyfile(signed, apk)
    run(
        "git",
        "archive",
        "--format=zip",
        "--prefix=galaxy-capture-tools/",
        f"--output={source}",
        args.source_ref,
    )
    signature = dist / f"GalaxyCaptureTools-{version}-signature.txt"
    signature.write_text(verification)
    build_info = dist / "release-metadata.json"
    build_info.write_text(
        json.dumps(
            {
                "schema": 1,
                "packageName": "net.ryuya_dev.galaxycapture",
                "versionCode": element["versionCode"],
                "versionName": version,
                "apk": apk.name,
                "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            },
            indent=2,
        )
        + "\n"
    )
    sums.write_text(
        "".join(
            hashlib.sha256(path.read_bytes()).hexdigest() + "  " + path.name + "\n"
            for path in (apk, source, signature, build_info)
        )
    )
    print(f"Release APK: {apk.name}\nSource: {source.name}\nChecksums: {sums.name}")


if __name__ == "__main__":
    main()
