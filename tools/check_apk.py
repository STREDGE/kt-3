"""Verify the game package, signing certificate and bundled resources."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import zipfile


ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "core/src/main/resources"


def check_content(apk):
    native = [f"lib/{abi}/lib{lib}.so" for abi in ("arm64-v8a", "armeabi-v7a")
              for lib in ("kt3gl", "gojni")]
    assets = [f for f in RESOURCES.rglob("*") if f.is_file() and not f.name.startswith(".")]
    if not assets:
        raise ValueError(f"Нет эталонных ресурсов в {RESOURCES}")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        if len(set(names)) != len(names):
            raise ValueError("Повторяющиеся имена в APK")
        for path in native:
            if z.getinfo(path).file_size == 0:
                raise ValueError(f"Пустая библиотека {path}")
        for source in assets:
            name = source.relative_to(RESOURCES).as_posix()
            if z.getinfo(name).file_size != source.stat().st_size or z.read(name) != source.read_bytes():
                raise ValueError(f"Ресурс отличается от исходного файла {name}")
    print(f"Библиотеки ARM: {len(native)}. Ресурсы, совпавшие с проектом: {len(assets)}.")


def main():
    parser = argparse.ArgumentParser(description="Сверить APK с текущим проектом без установки.")
    parser.add_argument("apk", type=Path)
    variant = parser.add_mutually_exclusive_group()
    variant.add_argument("--preview", action="store_true", help="Проверить отдельную сборку Preview")
    variant.add_argument("--recovery", action="store_true", help="Проверить сборку для параллельной установки")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    parser.add_argument("--tools", type=Path, default=Path(sdk) / "build-tools/35.0.0" if sdk else None)
    args = parser.parse_args()
    if not args.tools:
        parser.error("Укажи ANDROID_HOME или --tools с каталогом Android Build Tools.")
    apk = args.apk.resolve(strict=True)
    subprocess.run([args.tools / "apksigner", "verify", "--verbose", "--print-certs", apk], check=True)
    data = subprocess.check_output([args.tools / "aapt", "dump", "badging", apk], text=True)
    suffix = ".preview.graphics" if args.preview else ".recovery" if args.recovery else ""
    package = "io.kt3.svyaz" + suffix
    for prefix in (f"package: name='{package}' ", "launchable-activity: name='io.kt3.game.MainActivity'",
                   "sdkVersion:'24'", "targetSdkVersion:'35'"):
        line = next((s for s in data.splitlines() if s.startswith(prefix)), None)
        if not line:
            raise ValueError(f"В манифесте не найдено ожидаемое значение {prefix}")
        print(line)
    check_content(apk)
    h = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    print(f"SHA-256 APK: {h.hexdigest()}  {apk}")


if __name__ == "__main__":
    try:
        main()
    except (OSError, KeyError, ValueError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Проверка APK не пройдена. {error}")
