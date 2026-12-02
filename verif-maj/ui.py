#!/usr/bin/env python3
"""Pilote l'ecran de l'emulateur par adb : lire les textes affiches, appuyer sur l'un d'eux.

Volontairement sans dependance : `uiautomator dump` rend l'arbre de l'ecran en XML, les
textes Compose y figurent comme ceux des vues classiques.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True).stdout


def dump():
    """Arbre de la fenetre active, ou None si l'ecran change pendant la capture."""
    adb("shell", "uiautomator", "dump", "/sdcard/verif-ui.xml", check=False)
    xml = adb("exec-out", "cat", "/sdcard/verif-ui.xml", check=False)
    try:
        return ET.fromstring(xml)
    except ET.ParseError:
        return None


def nodes(root):
    return [] if root is None else [n for n in root.iter("node") if n.get("text")]


def screen():
    """L'arbre de l'ecran de l'application, jamais celui d'une fenetre du systeme.

    L'emulateur pose de temps a autre « Pixel Launcher isn't responding » par-dessus
    l'application : une lecture faite a cet instant ne voit plus qu'elle, et une lecture
    ratee ne voit rien. Toute lecture passe donc par ici : la fenetre est fermee, puis
    l'ecran relu. Une lecture unique a fait echouer a tort `verif-suivi` (execution
    n° 4) puis `verif-maj` (execution n° 8, le 2026-12-02 : la mise a jour etait bien
    proposee, la ligne suivante a lu la fenetre du systeme).

    Au bout de trente secondes, rend ce qu'il a : l'appelant dira ce qui lui manque.
    """
    deadline = time.time() + 30
    while True:
        root = dump()
        found = nodes(root)
        if (found and not dismiss_system_dialog(found)) or time.time() > deadline:
            return root
        time.sleep(1)


def texts():
    return [n.get("text") for n in nodes(screen())]


def find(label, exact=True):
    for node in nodes(screen()):
        text = node.get("text")
        if text == label or (not exact and label in text):
            return node
    return None


def dismiss_system_dialog(found):
    """Ferme la fenetre « ... isn't responding » qu'Android pose par-dessus l'application.

    Elle vient du lanceur de l'emulateur, deborde sur une machine lente : rien a voir
    avec l'application, mais uiautomator ne voit plus qu'elle. Deux verifications ont
    echoue ainsi le 2026-12-02, alors que l'application etait bien a l'ecran dessous.
    """
    if not any("isn't responding" in node.get("text") for node in found):
        return False
    for node in found:
        if node.get("text") == "Wait":
            tap(node)
            time.sleep(2)
            break
    return True


def wait_for(label, timeout=30, exact=True):
    """Attend qu'un texte apparaisse ; renvoie son noeud, ou None a l'expiration."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        found = nodes(dump())
        for node in found:
            text = node.get("text")
            if text == label or (not exact and label in text):
                return node
        dismiss_system_dialog(found)
        time.sleep(1)
    return None


def tap(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def tap_text(label, timeout=30, exact=True):
    node = wait_for(label, timeout, exact)
    if node is None:
        fail(f"« {label} » n'est pas a l'ecran")
    tap(node)


def show(title):
    print(f"--- {title} : {texts()}", flush=True)


def fail(message):
    print(f"ECHEC : {message}", flush=True)
    print(f"Ecran au moment de l'echec : {texts()}", flush=True)
    sys.exit(1)
