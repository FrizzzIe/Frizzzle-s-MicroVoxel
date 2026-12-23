#!/usr/bin/env python3
"""Cross-platform build script for Microvoxel's optional AVX2 native worldgen library."""
from __future__ import annotations

import argparse
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path

NATIVE_DIR = Path(__file__).resolve().parent
ROOT_DIR = NATIVE_DIR.parent


def find_java_home() -> Path:
    candidates: list[Path] = []
    if env_home := os.environ.get("JAVA_HOME"):
        candidates.append(Path(env_home))
    if javac := shutil.which("javac"):
        candidates.append(Path(javac).resolve().parent.parent)
    if os.name == "nt":
        for base in [Path(r"C:\Program Files\Microsoft"), Path(r"C:\Program Files\Eclipse Adoptium"), Path(r"C:\Program Files\Java")]:
            if base.is_dir():
                for child in sorted(base.glob("jdk-21*"), reverse=True):
                    candidates.append(child)
    else:
        for base in [Path("/usr/lib/jvm")]:
            if base.is_dir():
                for child in sorted(base.glob("*21*"), reverse=True):
                    candidates.append(child)

    for candidate in candidates:
        if (candidate / "include" / "jni.h").is_file():
            return candidate
    raise RuntimeError("Could not find a JDK with include/jni.h; set JAVA_HOME to a JDK 21 installation.")


def find_vcvars64() -> Path:
    vswhere_candidates = [
        Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")) / "Microsoft Visual Studio" / "Installer" / "vswhere.exe",
        Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Microsoft Visual Studio" / "Installer" / "vswhere.exe",
    ]
    for vswhere in vswhere_candidates:
        if vswhere.is_file():
            out = subprocess.check_output(
                [str(vswhere), "-latest", "-products", "*", "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64", "-property", "installationPath"],
                text=True,
                stderr=subprocess.DEVNULL,
            ).strip()
            if out:
                vcvars = Path(out) / "VC" / "Auxiliary" / "Build" / "vcvars64.bat"
                if vcvars.is_file():
                    return vcvars

    if vcinstall := os.environ.get("VCINSTALLDIR"):
        vcvars = Path(vcinstall) / "Auxiliary" / "Build" / "vcvars64.bat"
        if vcvars.is_file():
            return vcvars

    fallback_roots = [
        Path(r"C:\Program Files\Microsoft Visual Studio\2022\Enterprise"),
        Path(r"C:\Program Files\Microsoft Visual Studio\2022\Professional"),
        Path(r"C:\Program Files\Microsoft Visual Studio\2022\Community"),
        Path(r"C:\Program Files\Microsoft Visual Studio\2022\BuildTools"),
    ]
    for root in fallback_roots:
        vcvars = root / "VC" / "Auxiliary" / "Build" / "vcvars64.bat"
        if vcvars.is_file():
            return vcvars

    raise RuntimeError("Could not locate Visual Studio vcvars64.bat (install MSVC x64 Build Tools or set VCINSTALLDIR).")


def build_windows(java_home: Path, out_dir: Path, build_dir: Path) -> Path:
    vcvars = find_vcvars64()
    win_out = out_dir / "windows-x86_64"
    win_out.mkdir(parents=True, exist_ok=True)
    build_dir.mkdir(parents=True, exist_ok=True)

    jdk_inc = java_home / "include"
    jdk_win = jdk_inc / "win32"
    out_dll = win_out / "microvoxel-worldgen.dll"
    cpu_obj = build_dir / "cpu_probe.obj"
    wg_obj = build_dir / "microvoxel_worldgen.obj"
    implib = build_dir / "microvoxel-worldgen.lib"

    # cpu_probe.cpp MUST be compiled without /arch:AVX2 so hasAvx2() runs safely on older CPUs.
    bat = build_dir / "build_windows_native.bat"
    bat.write_text("\r\n".join([
        "@echo off",
        f'call "{vcvars}" > nul || exit /b 1',
        f'cl /nologo /std:c++17 /O2 /MT /EHsc /I"{jdk_inc}" /I"{jdk_win}" /c "{NATIVE_DIR / "cpu_probe.cpp"}" /Fo"{cpu_obj}" || exit /b 1',
        f'cl /nologo /std:c++17 /O2 /fp:precise /arch:AVX2 /MT /EHsc /I"{jdk_inc}" /I"{jdk_win}" /c "{NATIVE_DIR / "microvoxel_worldgen.cpp"}" /Fo"{wg_obj}" || exit /b 1',
        f'link /nologo /DLL /BREPRO /IMPLIB:"{implib}" /OUT:"{out_dll}" "{cpu_obj}" "{wg_obj}" || exit /b 1',
    ]) + "\r\n", encoding="utf-8")
    subprocess.run(["cmd.exe", "/c", str(bat)], check=True)
    for leftover in list(win_out.glob("*.lib")) + list(win_out.glob("*.exp")):
        leftover.unlink(missing_ok=True)
    if not out_dll.is_file():
        raise RuntimeError(f"Expected DLL was not produced: {out_dll}")
    return out_dll


def build_linux(java_home: Path, out_dir: Path, build_dir: Path) -> Path:
    compiler = shutil.which("clang++") or shutil.which("g++")
    if not compiler:
        raise RuntimeError("Could not find clang++ or g++ on PATH.")
    lin_out = out_dir / "linux-x86_64"
    lin_out.mkdir(parents=True, exist_ok=True)
    build_dir.mkdir(parents=True, exist_ok=True)

    jdk_inc = java_home / "include"
    jdk_lin = jdk_inc / "linux"
    out_so = lin_out / "libmicrovoxel-worldgen.so"
    cpu_obj = build_dir / "cpu_probe.o"
    wg_obj = build_dir / "microvoxel_worldgen.o"

    common_flags = ["-std=c++17", "-O2", "-fPIC", "-pthread", "-fvisibility=hidden", f"-I{jdk_inc}", f"-I{jdk_lin}"]
    # cpu_probe.cpp MUST NOT use -mavx2/-mfma so hasAvx2() runs safely on pre-AVX2 CPUs.
    subprocess.run([compiler, *common_flags, "-c", str(NATIVE_DIR / "cpu_probe.cpp"), "-o", str(cpu_obj)], check=True)
    subprocess.run([compiler, *common_flags, "-mavx2", "-mfma", "-fno-fast-math", "-ffp-contract=off", "-c", str(NATIVE_DIR / "microvoxel_worldgen.cpp"), "-o", str(wg_obj)], check=True)

    link_cmd = [compiler, "-shared", "-fPIC", "-pthread", "-Wl,-Bsymbolic", "-Wl,--exclude-libs,ALL", str(cpu_obj), str(wg_obj), "-o", str(out_so), "-lm"]
    if Path(compiler).name.startswith("g++"):
        link_cmd.insert(4, "-static-libstdc++")
        link_cmd.insert(5, "-static-libgcc")
    subprocess.run(link_cmd, check=True)
    if strip := shutil.which("strip"):
        subprocess.run([strip, "--strip-unneeded", str(out_so)], check=False)
    if not out_so.is_file():
        raise RuntimeError(f"Expected shared library was not produced: {out_so}")
    return out_so


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", choices=["auto", "windows", "linux"], default="auto")
    parser.add_argument("--out-dir", type=Path, default=ROOT_DIR / "common" / "src" / "main" / "resources" / "natives")
    parser.add_argument("--build-dir", type=Path, default=NATIVE_DIR / "build")
    args = parser.parse_args()

    target = args.target
    if target == "auto":
        sys_name = platform.system().lower()
        target = "windows" if "windows" in sys_name else "linux"

    java_home = find_java_home()
    out_dir = args.out_dir.resolve()
    build_dir = args.build_dir.resolve()

    if target == "windows":
        artifact = build_windows(java_home, out_dir, build_dir)
    else:
        artifact = build_linux(java_home, out_dir, build_dir)

    print(f"Built {artifact} ({artifact.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
