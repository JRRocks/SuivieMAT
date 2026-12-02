#!/usr/bin/env python3
"""Ressort du journal d'une execution les captures que verifier.py y a ecrites.

Usage : extraire.py <journal du job> <dossier de sortie>
Le journal se telecharge par l'API GitHub : repos/<depot>/actions/jobs/<id>/logs.
"""

import base64
import os
import re
import sys

# Chaque ligne du journal brut commence par un horodatage.
STAMP = re.compile(r"^\S+Z ")


def main():
    log, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    name, chunks = None, []
    with open(log, encoding="utf-8", errors="replace") as lines:
        for raw in lines:
            line = STAMP.sub("", raw.lstrip("﻿")).strip()
            if line.startswith("IMG-DEBUT "):
                name, chunks = line.split(" ", 1)[1], []
            elif line.startswith("IMG-FIN ") and name:
                with open(os.path.join(out, name + ".png"), "wb") as image:
                    image.write(base64.b64decode("".join(chunks)))
                print(name + ".png")
                name = None
            elif name:
                chunks.append(line)


if __name__ == "__main__":
    main()
