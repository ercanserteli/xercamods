"""Checks every mod's lang files against its en_us.json.

Usage: python check_lang.py
Flags lang files not named after a vanilla locale, invalid JSON, duplicate keys, non-string values, strings vanilla
cannot format, keys missing from or absent in en_us.json, and format arguments that differ from en_us.json.
Exits with 1 if anything is flagged.
"""
import glob
import json
import os
import re
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_DIR = os.path.dirname(SCRIPT_DIR)
ASSET_INDEXES = os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom", "assets", "indexes")
VANILLA_LANG_PREFIX = "minecraft/lang/"
REFERENCE = "en_us"
SPANISH_LOCALES = ("es_ar", "es_es", "es_mx", "es_uy", "es_ve")
# Same pattern vanilla TranslatableContents uses to split a translation into text and arguments
PLACEHOLDER = re.compile(r"%(?:(\d+)\$)?([A-Za-z%]|$)")


def mc_version(mod_folder):
    with open(os.path.join(REPO_DIR, mod_folder, "gradle.properties"), encoding="utf-8") as f:
        for line in f:
            if line.startswith("minecraft_version="):
                return line.split("=", 1)[1].strip()
    raise SystemExit(f"minecraft_version not found in {mod_folder}/gradle.properties")


def vanilla_locales(version):
    indexes = glob.glob(os.path.join(ASSET_INDEXES, f"{version}-*.json"))
    if not indexes:
        raise SystemExit(f"No {version} asset index in {ASSET_INDEXES}; run gradlew downloadAssets in a mod folder")
    with open(indexes[0], encoding="utf-8") as f:
        objects = json.load(f)["objects"]
    locales = {name[len(VANILLA_LANG_PREFIX):-len(".json")] for name in objects
               if name.startswith(VANILLA_LANG_PREFIX)}
    # en_us ships inside the client jar, not the asset index
    return locales | {REFERENCE}


def arguments(text):
    """Returns the 1-based argument indices a translation uses, or None when vanilla would show it unformatted."""
    if "%" in PLACEHOLDER.sub("", text):
        return None
    found = set()
    position = 0
    for match in PLACEHOLDER.finditer(text):
        index, conversion = match.groups()
        if conversion == "%":
            continue
        if conversion != "s":
            return None
        if index is None:
            position += 1
            found.add(position)
        else:
            found.add(int(index))
    return found


def format_arguments(found):
    return ", ".join(f"%{index}$s" for index in sorted(found)) or "none"


class LangChecker:
    def __init__(self):
        self.problems = 0
        self.locales = {}

    def report(self, path, message):
        self.problems += 1
        print(f"{os.path.relpath(path, REPO_DIR).replace(os.sep, '/')}: {message}")

    def load(self, path):
        duplicates = []

        def collect(pairs):
            keys = set()
            for key, _ in pairs:
                if key in keys:
                    duplicates.append(key)
                keys.add(key)
            return dict(pairs)

        try:
            with open(path, encoding="utf-8") as f:
                entries = json.load(f, object_pairs_hook=collect)
        except OSError as e:
            self.report(path, f"cannot read file: {e.strerror}")
            return None
        except ValueError as e:
            self.report(path, f"invalid JSON: {e}")
            return None
        if not isinstance(entries, dict):
            self.report(path, "expected a JSON object")
            return None
        for key in duplicates:
            self.report(path, f"duplicate key {key}")
        parsed = {}
        for key, value in entries.items():
            parsed[key] = arguments(value) if isinstance(value, str) else None
            if not isinstance(value, str):
                self.report(path, f"non-string value for {key}")
            elif parsed[key] is None:
                self.report(path, f"{key} has a stray % or a format other than %s, so vanilla shows it unformatted")
        return parsed

    def check_entries(self, path, entries, reference, *, partial=False):
        if entries is None or reference is None:
            return
        if not partial:
            for key in sorted(reference.keys() - entries.keys()):
                self.report(path, f"missing key {key}")
        for key in sorted(entries.keys() - reference.keys()):
            self.report(path, f"key not in {REFERENCE}: {key}")
        for key in sorted(reference.keys() & entries.keys()):
            expected, actual = reference[key], entries[key]
            if expected is not None and actual is not None and expected != actual:
                self.report(path, f"{key} uses arguments {format_arguments(actual)}, "
                                  f"{REFERENCE} uses {format_arguments(expected)}")

    def check_mod(self, reference_path):
        mod_folder = os.path.relpath(reference_path, REPO_DIR).split(os.sep)[0]
        version = mc_version(mod_folder)
        if version not in self.locales:
            self.locales[version] = vanilla_locales(version)
        reference = self.load(reference_path)
        for path in sorted(glob.glob(os.path.join(os.path.dirname(reference_path), "*.json"))):
            locale = os.path.basename(path)[:-len(".json")]
            if locale not in self.locales[version]:
                self.report(path, f"{locale} is not a Minecraft {version} locale code")
            if locale in SPANISH_LOCALES:
                self.report(path, "Spanish locales are generated from src/main/lang/spanish")
            elif locale != REFERENCE:
                self.check_entries(path, self.load(path), reference)

        spanish_dir = os.path.join(REPO_DIR, mod_folder, "src", "main", "lang", "spanish")
        base_path = os.path.join(spanish_dir, "base.json")
        self.check_entries(base_path, self.load(base_path), reference)
        for locale in SPANISH_LOCALES:
            path = os.path.join(spanish_dir, f"{locale}.json")
            if locale not in self.locales[version]:
                self.report(path, f"{locale} is not a Minecraft {version} locale code")
            self.check_entries(path, self.load(path), reference, partial=True)
        expected_files = {"base.json", *(f"{locale}.json" for locale in SPANISH_LOCALES)}
        for path in sorted(glob.glob(os.path.join(spanish_dir, "*.json"))):
            if os.path.basename(path) not in expected_files:
                self.report(path, "unexpected Spanish locale source")


def main():
    checker = LangChecker()
    references = sorted(glob.glob(os.path.join(REPO_DIR, "*", "src", "main", "resources", "assets", "*", "lang",
                                               f"{REFERENCE}.json")))
    if not references:
        raise SystemExit(f"No {REFERENCE}.json files found under {REPO_DIR}")
    for reference_path in references:
        checker.check_mod(reference_path)
    print(f"{checker.problems} problem(s) in the lang files of {len(references)} mod(s)")
    sys.exit(1 if checker.problems else 0)


if __name__ == "__main__":
    main()
