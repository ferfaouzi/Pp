#!/usr/bin/env python3
"""Affiche les lignes de Delegations.kt à partir du paquet npm map-tunisia (données OpenStreetMap, ODbL 1.0).
Usage : npm pack map-tunisia@1.4.0 && tar xzf map-tunisia-1.4.0.tgz && python3 build_delegations.py package/dist/data"""
import json, pathlib, sys
data = pathlib.Path(sys.argv[1])
IDS = {"11": "tunis", "12": "ariana", "13": "ben_arous", "14": "manouba", "15": "nabeul", "16": "zaghouan", "17": "bizerte", "21": "beja", "22": "jendouba", "23": "kef", "24": "siliana", "31": "sousse",
       "32": "monastir", "33": "mahdia", "34": "sfax", "41": "kairouan", "42": "kasserine", "43": "sidi_bouzid", "51": "gabes", "52": "medenine", "53": "tataouine", "61": "gafsa", "62": "tozeur", "63": "kebili"}
rows = sorted(json.loads((data / "delegations.json").read_text(encoding="utf-8")), key=lambda d: d["ins_code"])
for d in rows:
    print("|".join([d["ins_code"], IDS[d["ins_code"][:2]], d["name_fr"], d["name_ar"], "%.4f" % float(d["label_lat"]), "%.4f" % float(d["label_lon"])]))
