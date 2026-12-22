"""Сборка APK без Gradle.

Модули: what-app-sees («Что видит приложение») и test-vpn («Тестовый VPN без интернета»).
Идентификаторы приложений, версии и адрес репозитория записаны только здесь, в блоке настроек ниже.

Нужно: Python 3.9+, JDK 17 (javac и keytool в PATH), Android SDK с platforms/android-35 и build-tools 36.0.0.
Путь к SDK: переменная ANDROID_HOME (или ANDROID_SDK_ROOT); на Windows без неё берётся %LOCALAPPDATA%\\Android\\Sdk.
Пароль хранилища ключа подписи: переменная NETSEE_KEYSTORE_PASS (не меньше 6 знаков).
Путь к своему хранилищу: переменная NETSEE_KEYSTORE. Без неё берётся build/debug.keystore: при первой сборке
оно создаётся само и в репозиторий не идёт.

Запуск из этой папки: python build.py [модуль ...]; без аргументов собираются все модули, папки которых есть рядом.
Готовые APK лежат в dist/.
"""
import hashlib
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
BUILD = HERE / "build"
DIST = HERE / "dist"
KEY_ENV = "NETSEE_KEYSTORE"
KEY = Path(os.environ.get(KEY_ENV) or BUILD / "debug.keystore").resolve()
PASS_ENV = "NETSEE_KEYSTORE_PASS"
EXE = ".exe" if os.name == "nt" else ""
BAT = ".bat" if os.name == "nt" else ""
MIN_SDK, TARGET_SDK = "29", "35"

# ---- Настройки: менять только здесь ----
REPO = "https://github.com/MarkSinD/what-apps-see"
# модуль: (идентификатор приложения, код версии, имя версии, имя файла в dist/)
MODULES = {
    "what-app-sees": ("io.github.marksind.whatappsees", "4", "2.1", "what-app-sees-2.1.apk"),
    "test-vpn": ("io.github.marksind.testvpn", "3", "1.2", "test-vpn-1.2.apk"),
}
OBSERVERS = ["what-app-sees"]  # модули, которые тестовый VPN умеет исключать из туннеля
# ----------------------------------------

ZIP_TIME = (1980, 1, 1, 0, 0, 0)  # постоянное время записи classes.dex


def fail(msg):
    print("ошибка:", msg, file=sys.stderr)
    sys.exit(2)


def sdk():
    root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not root and os.environ.get("LOCALAPPDATA"):
        root = str(Path(os.environ["LOCALAPPDATA"]) / "Android" / "Sdk")
    if not root:
        fail("не найден Android SDK: задайте переменную ANDROID_HOME")
    root = Path(root)
    jar = root / "platforms" / "android-35" / "android.jar"
    bt = root / "build-tools" / "36.0.0"
    if not jar.is_file():
        fail(f"нет platforms/android-35 в SDK ({root}); поставьте её через sdkmanager")
    if not bt.is_dir():
        fail(f"нет build-tools/36.0.0 в SDK ({root}); поставьте их через sdkmanager")
    return jar, bt


def run(*cmd):
    # Пароль в аргументы не попадает: keytool и apksigner читают его из переменной окружения.
    here = str(HERE) + os.sep
    print(">", Path(str(cmd[0])).name, *(str(c).replace(here, "") for c in cmd[1:]))
    subprocess.run([str(c) for c in cmd], check=True)


def password():
    p = os.environ.get(PASS_ENV)
    if not p:
        fail(f"задайте пароль хранилища ключа в переменной {PASS_ENV}. "
             "Для нового хранилища подойдёт любой пароль от 6 знаков; для готового нужен тот, с которым его создали")
    if len(p) < 6:
        fail(f"пароль в {PASS_ENV} короче 6 знаков: keytool такой не примет")


def keystore():
    if KEY.is_file():
        return
    if os.environ.get(KEY_ENV):
        fail(f"{KEY_ENV} указывает на файл, которого нет: {KEY}. Новый ключ вместо него не создаётся")
    run("keytool", "-genkeypair", "-keystore", KEY, "-storepass:env", PASS_ENV, "-keypass:env", PASS_ENV,
        "-alias", "debug", "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650", "-dname", "CN=debug")


def out_dir(name):
    out = (BUILD / name).resolve()
    if out.parent != BUILD.resolve():
        fail(f"каталог сборки вне build/: {out}")
    return out


def generate(src, out):
    """Настройки из начала файла: класс Ids для Java и список <queries> в манифесте. Возвращает путь к манифесту."""
    ids = [MODULES[m][0] for m in OBSERVERS]
    text = (src / "AndroidManifest.xml").read_text("utf-8")
    pkg = re.search(r'package="([\w.]+)"', text).group(1)
    quoted = ", ".join(f'"{i}"' for i in ids)
    (out / "gen" / "Ids.java").write_text(
        f"package {pkg};\n\n/** Создан build.py из его настроек. */\nfinal class Ids {{\n"
        f'    static final String REPO = "{REPO}";\n    static final String[] OBSERVERS = {{{quoted}}};\n}}\n', "utf-8")
    manifest = out / "AndroidManifest.xml"
    manifest.write_text(text.replace("<!-- OBSERVERS -->",
                                     "".join(f'<package android:name="{i}" />' for i in ids)), "utf-8")
    return manifest


def build(name, jar, bt):
    src = HERE / name
    out = out_dir(name)
    shutil.rmtree(out, ignore_errors=True)
    (out / "classes").mkdir(parents=True)
    (out / "dex").mkdir()
    (out / "gen").mkdir()
    unsigned = out / "unsigned.apk"
    app_id, code, vname, file_name = MODULES[name]
    link = [bt / f"aapt2{EXE}", "link", "-o", unsigned, "--manifest", generate(src, out), "-I", jar,
            "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK,
            "--version-code", code, "--version-name", vname, "--rename-manifest-package", app_id]
    res = src / "res"
    default, ru = res / "values" / "strings.xml", res / "values-ru" / "strings.xml"
    if ru.exists() and default.read_bytes() != ru.read_bytes():
        fail(f"{name}: values-ru/strings.xml должен совпадать с values/strings.xml")
    if res.is_dir():
        flat = out / "res.zip"
        run(bt / f"aapt2{EXE}", "compile", "--dir", res, "-o", flat)
        link += [flat, "--java", out / "gen"]
    run(*link)
    java = sorted(str(p) for p in (src / "src").rglob("*.java"))
    java += sorted(str(p) for p in (out / "gen").rglob("*.java"))
    run("javac", "--release", "11", "-encoding", "UTF-8", "-Xlint:-options", "-cp", jar, "-d", out / "classes", *java)
    classes = sorted(str(p) for p in (out / "classes").rglob("*.class"))
    run(bt / f"d8{BAT}", "--release", "--min-api", MIN_SDK, "--lib", jar, "--output", out / "dex", *classes)
    with zipfile.ZipFile(unsigned, "a") as z:
        info = zipfile.ZipInfo("classes.dex", ZIP_TIME)
        info.compress_type = zipfile.ZIP_STORED
        z.writestr(info, (out / "dex" / "classes.dex").read_bytes())
    aligned = out / "aligned.apk"
    run(bt / f"zipalign{EXE}", "-f", "-p", "4", unsigned, aligned)
    DIST.mkdir(exist_ok=True)
    final = DIST / file_name
    run(bt / f"apksigner{BAT}", "sign", "--ks", KEY, "--ks-pass", f"env:{PASS_ENV}", "--v4-signing-enabled", "false",
        "--out", final, aligned)
    run(bt / f"apksigner{BAT}", "verify", "--print-certs", final)
    print("SHA-256 до подписи", hashlib.sha256(aligned.read_bytes()).hexdigest(), name)
    print("SHA-256", hashlib.sha256(final.read_bytes()).hexdigest(), final.name)


def main(args):
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8")  # консоль Windows по умолчанию не в UTF-8
    names = args or [n for n in MODULES if (HERE / n).is_dir()]
    unknown = [n for n in names if n not in MODULES]
    if unknown:
        fail(f"неизвестный модуль: {', '.join(unknown)}; есть {', '.join(MODULES)}")
    missing = [n for n in names if not (HERE / n / "AndroidManifest.xml").is_file()]
    if missing:
        fail(f"нет папки модуля с AndroidManifest.xml: {', '.join(missing)}")
    jar, bt = sdk()
    password()
    BUILD.mkdir(exist_ok=True)
    keystore()
    for n in names:
        build(n, jar, bt)


if __name__ == "__main__":
    main(sys.argv[1:])
