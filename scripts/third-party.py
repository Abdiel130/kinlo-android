#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# Copyright (C) 2026 Abdiel Chávez
"""Genera app/src/main/assets/third_party.json: las bibliotecas que viajan dentro del APK de
release, con su licencia y el texto que hay que distribuir junto con ellas, más las fuentes y la
licencia de Kinlo.

Se corre a mano cada vez que cambian las dependencias (una prueba avisa si se olvida):

    python3 scripts/third-party.py

La lista sale de Gradle (`releaseRuntimeClasspath`). La licencia de cada biblioteca se lee de su
POM, que se descarga de Google Maven o Maven Central y se guarda en build/third-party/poms. Si
una biblioteca declara una licencia que este script no conoce, se detiene: hay que revisarla.
"""

import hashlib
import json
import os
import pathlib
import re
import subprocess
import sys
import urllib.request
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "assets" / "third_party.json"
CACHE = ROOT / "build" / "third-party" / "poms"
LICENSES = ROOT / "licenses"
REPOSITORIES = [
    "https://dl.google.com/dl/android/maven2",
    "https://repo1.maven.org/maven2",
]
# Lo que decide si el listado sigue al día: dónde se declaran las dependencias.
INPUTS = ["gradle/libs.versions.toml", "app/build.gradle.kts"]
# La versión propia de la app no cambia a los terceros: subirla con up-version.sh no debe
# obligar a regenerar el listado. ThirdPartyListingTest quita lo mismo.
OWN_VERSION = re.compile(r"(?m)^([ \t]*version(?:Code|Name)[ \t]*=[ \t]*).*$")
MAX_PARENTS = 6

# Cómo escriben los POM cada licencia, a su identificador SPDX.
SPDX = {
    "the apache software license, version 2.0": "Apache-2.0",
    "apache license, version 2.0": "Apache-2.0",
    "apache 2.0": "Apache-2.0",
    "apache-2.0": "Apache-2.0",
    "the apache license, version 2.0": "Apache-2.0",
    "the mit license": "MIT",
    "mit license": "MIT",
    "mit": "MIT",
    "bsd-3-clause": "BSD-3-Clause",
    "new bsd license": "BSD-3-Clause",
}
# Texto de cada licencia; las que llevan copyright reciben el del autor arriba.
TEXTS = {"Apache-2.0": "Apache-2.0.txt", "MIT": "MIT.txt", "BSD-3-Clause": "BSD-3-Clause.txt"}
NEEDS_COPYRIGHT = {"MIT", "BSD-3-Clause"}


def gradle_coordinates() -> set[tuple[str, str, str]]:
    env = dict(os.environ)
    out = subprocess.run(
        ["./gradlew", "-q", ":app:dependencies", "--configuration", "releaseRuntimeClasspath"],
        cwd=ROOT, check=True, capture_output=True, text=True, env=env,
    ).stdout
    found = set()
    for line in out.splitlines():
        if "(c)" in line or "(n)" in line:
            continue
        match = re.search(r"([\w.\-]+):([\w.\-]+):([\w.\-]+)(?: -> ([\w.\-]+))?", line)
        if match:
            found.add((match[1], match[2], match[4] or match[3]))
    return found


def pom(group: str, artifact: str, version: str) -> ET.Element | None:
    path = CACHE / group / f"{artifact}-{version}.pom"
    if not path.exists():
        relative = f'{group.replace(".", "/")}/{artifact}/{version}/{artifact}-{version}.pom'
        for repository in REPOSITORIES:
            try:
                with urllib.request.urlopen(f"{repository}/{relative}", timeout=30) as response:
                    data = response.read()
            except OSError:
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            break
        else:
            return None
    text = path.read_text(encoding="utf-8")
    # Sin espacios de nombres, para buscar con rutas simples.
    text = re.sub(r'\sxmlns(:\w+)?="[^"]*"', "", text)
    text = re.sub(r'\s\w+:\w+="[^"]*"', "", text)
    return ET.fromstring(text.encode("utf-8"))


def find(element: ET.Element, path: str) -> str:
    node = element.find(path)
    return (node.text or "").strip() if node is not None else ""


def describe(group: str, artifact: str, version: str) -> dict | None:
    """Licencias, autores y enlace, subiendo a los POM padre si el propio no los dice."""
    licenses, authors, url = [], "", ""
    coordinates = (group, artifact, version)
    for _ in range(MAX_PARENTS):
        element = pom(*coordinates)
        if element is None:
            return None
        if not licenses:
            licenses = [find(lic, "name") for lic in element.findall("licenses/license")]
        if not authors:
            authors = find(element, "organization/name") or ", ".join(
                find(dev, "name") for dev in element.findall("developers/developer")
                if find(dev, "name")
            )
        url = url or find(element, "url") or find(element, "scm/url")
        parent = element.find("parent")
        if licenses and authors and url or parent is None:
            break
        coordinates = (find(parent, "groupId"), find(parent, "artifactId"), find(parent, "version"))
    return {"licenses": licenses, "authors": authors, "url": url}


def read(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n").strip()


class Texts:
    def __init__(self) -> None:
        self.items: list[str] = []
        self.index: dict[str, int] = {}

    def add(self, text: str) -> int:
        if text not in self.index:
            self.index[text] = len(self.items)
            self.items.append(text)
        return self.index[text]


def license_text(spdx: str, authors: str) -> str:
    body = read(LICENSES / TEXTS[spdx])
    if spdx in NEEDS_COPYRIGHT:
        lines = body.splitlines()
        body = "\n".join(line for line in lines if "<copyright holders>" not in line).strip()
        return f"Copyright (c) {authors}\n\n{body}" if authors else body
    return body


def main() -> int:
    texts = Texts()
    components, problems = [], []
    for group, artifact, version in sorted(gradle_coordinates()):
        # Un BOM solo fija versiones: no trae código al APK.
        if artifact.endswith("-bom"):
            continue
        info = describe(group, artifact, version)
        if info is None:
            problems.append(f"{group}:{artifact}:{version}: no se encontró su POM")
            continue
        spdx = [SPDX.get(name.strip().lower()) for name in info["licenses"]]
        if not spdx or None in spdx:
            problems.append(f"{group}:{artifact}:{version}: licencia desconocida {info['licenses']}")
            continue
        # Un POM con varias licencias no dice si se elige una o aplican todas: se incluyen todas.
        unique = list(dict.fromkeys(spdx))
        if any(s not in TEXTS for s in unique):
            problems.append(f"{group}:{artifact}:{version}: falta el texto de {unique}")
            continue
        components.append({
            "name": f"{group}:{artifact}",
            "version": version,
            "license": " AND ".join(unique),
            "kind": "library",
            "authors": info["authors"],
            "url": info["url"],
            "texts": [texts.add(license_text(s, info["authors"])) for s in unique],
        })

    for name, file, url in [
        ("Geist", "OFL-Geist.txt", "https://github.com/vercel/geist-font"),
        ("Geist Mono", "OFL-Geist.txt", "https://github.com/vercel/geist-font"),
        ("Instrument Serif", "OFL-InstrumentSerif.txt",
         "https://github.com/Instrument/instrument-serif"),
    ]:
        text = read(LICENSES / file)
        holder = re.sub(r"^Copyright\s+(\(c\)\s*)?\d{4}(-\d{4})?\s*", "", text.splitlines()[0])
        components.append({
            "name": name,
            "version": "",
            "license": "OFL-1.1",
            "kind": "font",
            "authors": holder.split(" (")[0],
            "url": url,
            "texts": [texts.add(text)],
        })

    if problems:
        print("Revisa a mano:", *problems, sep="\n  ", file=sys.stderr)
        return 1

    components.sort(key=lambda c: c["name"].lower())
    digest = hashlib.sha256()
    for name in INPUTS:
        text = (ROOT / name).read_bytes().decode("utf-8")
        digest.update(OWN_VERSION.sub(r"\g<1>", text).encode("utf-8"))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({
        "inputs_sha256": digest.hexdigest(),
        "own_license": read(ROOT / "LICENSE"),
        "components": components,
        "texts": texts.items,
    }, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{len(components)} componentes y {len(texts.items)} textos en {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
