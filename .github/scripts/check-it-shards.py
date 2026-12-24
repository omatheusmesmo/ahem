#!/usr/bin/env python3
"""Fails when an integration test class would run in no CI shard or in more than one.

The shards are the it-shard-<name> profiles of ahem-server/pom.xml and the matrix of the
integration-shard job of ci.yml. The "others" shard builds the whole reactor, so the
integration tests of every other module run there and only there.
"""

import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
POM = ROOT / "ahem-server" / "pom.xml"
WORKFLOW = ROOT / ".github" / "workflows" / "ci.yml"
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
PREFIX = "it-shard-"
FULL_REACTOR_SHARD = "others"
SOURCES = "/src/test/java/"
DEFAULT_INCLUDES = ["**/IT*.java", "**/*IT.java", "**/*ITCase.java"]


def to_regex(pattern):
    """Translates the Ant style pattern of Failsafe into a regular expression."""
    tokens = {"**/": "(?:.*/)?", "**": ".*", "*": "[^/]*", "?": "[^/]"}
    parts = re.split(r"(\*\*/|\*\*|\*|\?)", pattern)
    return re.compile("".join(tokens.get(part, re.escape(part)) for part in parts))


def matches(path, patterns):
    return any(to_regex(pattern).fullmatch(path) for pattern in patterns)


def read_shards():
    shards = {}
    for profile in ElementTree.parse(POM).getroot().findall("m:profiles/m:profile", NS):
        name = profile.findtext("m:id", namespaces=NS)
        if not name.startswith(PREFIX):
            continue
        includes = [e.text for e in profile.findall(".//m:includes/m:include", NS)]
        excludes = [e.text for e in profile.findall(".//m:excludes/m:exclude", NS)]
        shards[name.removeprefix(PREFIX)] = (includes or DEFAULT_INCLUDES, excludes)
    return shards


def read_matrix():
    found = re.search(r"^\s+shard: \[([^\]]*)\]", WORKFLOW.read_text(), re.MULTILINE)
    return [name.strip() for name in found.group(1).split(",")] if found else []


def integration_tests():
    listed = subprocess.run(
        ["git", "ls-files", "*.java"], cwd=ROOT, check=True, capture_output=True, text=True
    ).stdout.splitlines()
    for file in listed:
        module, separator, path = file.partition(SOURCES)
        if separator and matches(path, DEFAULT_INCLUDES):
            yield module, path


def shards_of(module, path, shards):
    if module != POM.parent.name:
        return [FULL_REACTOR_SHARD]
    return [
        name
        for name, (includes, excludes) in shards.items()
        if matches(path, includes) and not matches(path, excludes)
    ]


def main():
    shards = read_shards()
    matrix = read_matrix()
    errors = []
    if sorted(matrix) != sorted(shards) or FULL_REACTOR_SHARD not in matrix:
        errors.append(f"the matrix {matrix} and the profiles {sorted(shards)} differ")
    counts = dict.fromkeys(shards, 0)
    total = 0
    for module, path in integration_tests():
        total += 1
        selected = shards_of(module, path, shards)
        if len(selected) != 1:
            errors.append(f"{module}{SOURCES}{path} is in {len(selected)} shards: {selected}")
        for name in selected:
            counts[name] = counts.get(name, 0) + 1
    errors.extend(f"the shard {name} has no integration test" for name, count in counts.items() if not count)
    print(f"{total} integration test classes: " + ", ".join(f"{n} {c}" for n, c in counts.items()))
    for error in errors:
        print(f"::error::{error}")
    return 1 if errors or not total else 0


if __name__ == "__main__":
    sys.exit(main())
